package com.momentliving.filter;

import cn.hutool.core.util.StrUtil;
import com.momentliving.constant.RedisConstants;
import com.momentliving.properties.InternalAuthProperties;
import com.momentliving.properties.JwtProperties;
import com.momentliving.security.InternalRequestSigner;
import com.momentliving.utils.JwtUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * ★ 网关统一鉴权过滤器（GlobalFilter：对所有路由生效）
 *
 * 📌 核心职责（按 filter() 方法的执行顺序）：
 * 1. 进门先剥离客户端伪造的内部身份头（X-User-Id 等只允许由本过滤器签名写入）
 * 2. 先拒绝 /feign/ 内部接口，再执行白名单（精确 → 前缀 → GET 方法感知）
 * 3. 解析 JWT AccessToken → 获取 userId 与 role（自包含身份，无需查库）
 * 4. 按 role 回查对应 Redis 登录态（获得服务端吊销能力）
 * 5. 滑动续期（仅用户态，活跃用户 7 天不过期；管理端/商家端不续期）
 * 6. HMAC 签名身份头后放行（下游 InternalRequestVerifier 验签后才信任 X-User-Id）
 *
 * 📌 为什么进出都要动身份头：
 * 进门剥离——白名单路径不做鉴权，若不剥离，攻击者打白名单接口时可以自带
 * X-User-Id 伪造任意身份（下游拦截器会信任这些头）；
 * 出门签名——方法+路径+时间戳+nonce+身份 拼成 canonical 串做 HmacSHA256，
 * 下游用同一 secret 重算并常量时间比对，60 秒时钟窗防重放，
 * 即使内网被攻破也不能裸信 header。
 */
@Component
@Slf4j
public class AuthGlobalFilter implements GlobalFilter, Ordered {

    /** 商家端模式仅放行 /merchant/**、AI 商家助手与共享文件服务。 */
    private static final String MERCHANT_PREFIX = "/merchant/";
    private static final String MERCHANT_AI_PREFIX = "/ai/merchant/";

    private final JwtProperties jwtProperties;
    private final InternalAuthProperties internalAuthProperties;
    private final ReactiveStringRedisTemplate redisTemplate;

    public AuthGlobalFilter(JwtProperties jwtProperties,
                            InternalAuthProperties internalAuthProperties,
                            ReactiveStringRedisTemplate redisTemplate) {
        this.jwtProperties = jwtProperties;
        this.internalAuthProperties = internalAuthProperties;
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // ========== 1. 进门先剥离客户端伪造的内部身份头 ==========
        // 注意：剥离后重建 exchange，后续所有判断都基于"干净"的请求
        ServerHttpRequest cleanRequest = stripInternalHeaders(exchange.getRequest());
        ServerWebExchange cleanExchange = exchange.mutate().request(cleanRequest).build();
        String path = cleanRequest.getURI().getPath();
        HttpMethod method = cleanRequest.getMethod();

        // ========== 2. 内部路径优先拒绝 ==========
        // 必须早于公共 GET 白名单。例如 /voucher/feign/** 同时匹配 /voucher/**，
        // 如果先判断白名单，就会把内部接口交给下游兜底，网关边界本身出现缺口。
        if (isInternalPath(path)) {
            return forbidden(cleanExchange, "内部接口禁止外部访问");
        }

        // ========== 3. 三级白名单（精确 → 前缀 → GET 方法感知） ==========
        // 白名单路径不做任何鉴权，但身份头已在第 1 步剥离，下游拿到的永远是"干净"请求
        if (isPublic(path, method)) {
            log.debug("白名单放行: {}", path);
            return chain.filter(cleanExchange);
        }

        // ========== 4. 校验 Token 是否携带 + JWT 验签解析身份 ==========
        // 签名校验 + 过期校验都在 JwtUtils 内完成，伪造/过期的 token 会抛异常
        // AccessToken 携带 userId + role；RefreshToken 使用独立密钥，不能冒充业务 AccessToken。
        String token = cleanRequest.getHeaders().getFirst(jwtProperties.getTokenName());
        if (StrUtil.isBlank(token)) {
            log.warn("未携带 Token: {}", path);
            return unauthorized(cleanExchange, "未登录，请先登录");
        }
        JwtUtils.AccessIdentity identity;
        try {
            identity = JwtUtils.getAccessIdentity(token, jwtProperties.getAccessSecret());
        } catch (Exception e) {
            log.warn("Token 解析失败: {} -> {}", path, e.getMessage());
            return unauthorized(cleanExchange, "Token 无效或已过期");
        }

        Long userId = identity.userId();
        String role = identity.role();
        if (!isRoleAllowed(role, path, method)) {
            log.warn("角色越权访问: role={}, id={}, method={}, path={}", role, userId, method, path);
            return forbidden(cleanExchange, "无权访问该资源");
        }

        // ========== 5. 响应式登录态回查 ==========
        // USER 使用 GETEX 一次往返同时读取并滑动续期；ADMIN/MERCHANT 的短期 token 必须与 Redis 完全一致。
        String loginKey = loginKey(role, userId);
        Mono<String> state = JwtUtils.ROLE_USER.equals(role)
                ? redisTemplate.opsForValue().getAndExpire(loginKey, Duration.ofDays(7))
                : redisTemplate.opsForValue().get(loginKey);
        return state
                .filter(value -> isValidLoginState(role, value, token))
                .switchIfEmpty(Mono.defer(() -> unauthorized(cleanExchange, "登录已过期，请重新登录").then(Mono.empty())))
                .flatMap(value -> chain.filter(withSignedIdentity(cleanExchange, userId, role)));
    }

    private String loginKey(String role, Long id) {
        return switch (role) {
            case JwtUtils.ROLE_ADMIN -> RedisConstants.LOGIN_ADMIN_KEY + id;
            case JwtUtils.ROLE_MERCHANT -> RedisConstants.LOGIN_MERCHANT_KEY + id;
            case JwtUtils.ROLE_USER -> RedisConstants.LOGIN_USER_KEY + id;
            default -> throw new IllegalArgumentException("未知角色: " + role);
        };
    }

    private boolean isValidLoginState(String role, String stored, String token) {
        if (StrUtil.isBlank(stored)) return false;
        return JwtUtils.ROLE_USER.equals(role) || stored.equals(token);
    }

    private boolean isInternalPath(String path) {
        return path.startsWith("/feign/") || path.contains("/feign/");
    }

    /** 路由级角色授权：默认用户域；管理、商家和共享能力使用显式边界。 */
    private boolean isRoleAllowed(String role, String path, HttpMethod method) {
        boolean adminOnly = path.startsWith("/admin/")
                || path.startsWith("/ai/knowledge/")
                || ((path.equals("/shop") || path.startsWith("/shop/"))
                    && !path.startsWith("/shop/favorite/")
                    && !HttpMethod.GET.equals(method))
                || ((path.equals("/voucher") || path.startsWith("/voucher/"))
                    && !HttpMethod.GET.equals(method));
        boolean merchantOnly = path.startsWith(MERCHANT_PREFIX) || path.startsWith(MERCHANT_AI_PREFIX);
        if (adminOnly) return JwtUtils.ROLE_ADMIN.equals(role);
        if (merchantOnly) return JwtUtils.ROLE_MERCHANT.equals(role);
        if (path.startsWith("/file/") || path.startsWith("/ai/chat")) {
            return JwtUtils.ROLE_USER.equals(role) || JwtUtils.ROLE_ADMIN.equals(role)
                    || JwtUtils.ROLE_MERCHANT.equals(role);
        }
        return JwtUtils.ROLE_USER.equals(role);
    }

    /** 三级白名单：①精确 Set ②前缀 List ③GET 方法感知（读接口放行、写接口拦下） */
    private boolean isPublic(String path, HttpMethod method) {
        // ① 精确白名单：路径完全相等才放行。登录类端点是"一个动作"而非"一段资源"，
        //    /pay/alipay/notify 只有这一个无登录态端点，安全靠 RSA2 验签 + 金额一致性校验
        if (EXACT_WHITE_LIST.contains(path)) {
            return true;
        }
        // ② 前缀白名单：整段工具型资源（Swagger/API 文档/WS 握手）
        if (PREFIX_WHITE_LIST.stream().anyMatch(path::startsWith)) {
            return true;
        }
        // ③ 方法感知：只放行 GET 读接口（/shop/favorite 是用户态写操作，排除在外）
        if (!HttpMethod.GET.equals(method)) {
            return false;
        }
        return (path.startsWith("/shop/") && !path.startsWith("/shop/favorite"))
                || path.startsWith("/shop-type")
                || path.startsWith("/voucher/")
                || path.startsWith("/review/");
    }

    /** 精确白名单：前缀匹配会误伤的"单动作"端点 */
    private static final Set<String> EXACT_WHITE_LIST = Set.of(
            "/user/code",           // 发送验证码
            "/user/login",          // 登录
            "/user/refresh",        // 刷新 Token（RefreshToken 自证身份）
            "/user/password/reset", // 找回密码（邮箱验证码自证身份；/user/password 改密码需登录）
            "/admin/login",         // 管理端登录
            "/merchant/login",      // 商家登录
            "/merchant/apply",      // 商家入驻申请：未登录提交，审核通过后才生成账号
            "/pay/alipay/notify",   // 支付宝异步回调：无登录态，安全靠 RSA2 验签
            "/blog/hot",            // 热门博客
            "/doc.html",            // Knife4j 文档
            "/favicon.ico"          // 浏览器图标
    );

    /** 前缀白名单：整段工具型资源 */
    private static final List<String> PREFIX_WHITE_LIST = List.of(
            "/swagger-ui",          // Swagger UI
            "/v3/api-docs",         // OpenAPI 规范
            "/ws/"                  // WS 握手（token 在 query，由 chat-service 握手拦截器校验）
    );

    /** 进门剥离：内部身份头共 7 个，一个都不许从外部带进来 */
    private ServerHttpRequest stripInternalHeaders(ServerHttpRequest request) {
        return request.mutate().headers(headers -> {
            headers.remove(InternalRequestSigner.USER_ID);
            headers.remove(InternalRequestSigner.ADMIN_ID);
            headers.remove(InternalRequestSigner.MERCHANT_ID);
            headers.remove(InternalRequestSigner.MERCHANT_SHOP_ID);
            headers.remove(InternalRequestSigner.TIMESTAMP);
            headers.remove(InternalRequestSigner.NONCE);
            headers.remove(InternalRequestSigner.SIGNATURE);
        }).build();
    }

    /** 出门签名：按身份类型写入对应身份头 + 时间戳/nonce/HMAC 签名 */
    private ServerWebExchange withSignedIdentity(ServerWebExchange exchange, Long userId, String role) {
        ServerHttpRequest request = exchange.getRequest();
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString();
        // 三种身份互斥：只有命中的那一端写入自己的身份头，其余传 null（canonical 串中为空串）
        String uid = JwtUtils.ROLE_USER.equals(role) ? userId.toString() : null;
        String adminId = JwtUtils.ROLE_ADMIN.equals(role) ? userId.toString() : null;
        String merchantId = JwtUtils.ROLE_MERCHANT.equals(role) ? userId.toString() : null;
        String signature = InternalRequestSigner.sign(
                internalAuthProperties.requiredSecret(), request.getMethod().name(),
                request.getURI().getPath(), timestamp, nonce, uid, adminId, merchantId, null);

        ServerHttpRequest signed = request.mutate().headers(headers -> {
            if (uid != null) headers.set(InternalRequestSigner.USER_ID, uid);
            if (adminId != null) headers.set(InternalRequestSigner.ADMIN_ID, adminId);
            if (merchantId != null) headers.set(InternalRequestSigner.MERCHANT_ID, merchantId);
            headers.set(InternalRequestSigner.TIMESTAMP, timestamp);
            headers.set(InternalRequestSigner.NONCE, nonce);
            headers.set(InternalRequestSigner.SIGNATURE, signature);
        }).build();
        return exchange.mutate().request(signed).build();
    }

    /** 401 统一返回：业务服务解析 Result{code,msg,data} */
    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().set("Content-Type", "application/json;charset=UTF-8");
        String body = "{\"code\":401,\"msg\":\"" + message + "\",\"data\":null}";
        return response.writeWith(Mono.just(response.bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8))));
    }

    private Mono<Void> forbidden(ServerWebExchange exchange, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().set("Content-Type", "application/json;charset=UTF-8");
        String body = "{\"code\":403,\"msg\":\"" + message + "\",\"data\":null}";
        return response.writeWith(Mono.just(response.bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8))));
    }

    @Override
    public int getOrder() {
        return 0;
    }
}
