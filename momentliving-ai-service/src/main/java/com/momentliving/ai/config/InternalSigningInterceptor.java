package com.momentliving.ai.config;

import com.momentliving.properties.InternalAuthProperties;
import com.momentliving.security.InternalRequestSigner;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

/**
 * ai-service → 上游微服务（shop/blog/voucher/merchant）的 HMAC 签名拦截器。
 *
 * <p>修复的 bug：下游服务的 UserContextInterceptor 在请求携带 X-User-Id 等内部身份头时
 * 会强制验签（InternalRequestVerifier.verify），而 ai-service 之前只发裸身份头不带签名，
 * internal-auth.enabled=true 时所有工具调用被 401 拒绝。
 *
 * <p>签名算法与服务端完全一致（复用 common 的 InternalRequestSigner）：
 * canonical = METHOD\npath\ntimestamp\nnonce\nuserId\nadminId\nmerchantId\nmerchantShopId，
 * HmacSHA256 → URL-safe Base64。注意 path 只签 URI 路径、不含 query（服务端用
 * request.getRequestURI() 校验，天然不含 query）。
 *
 * <p>执行时机：RestClient requestInterceptor 在请求头装配完成后运行，
 * ToolSupport 已写入的身份头（X-User-Id 等）可被本拦截器读取参与签名。
 */
public class InternalSigningInterceptor implements ClientHttpRequestInterceptor {

    private final InternalAuthProperties properties;

    public InternalSigningInterceptor(InternalAuthProperties properties) {
        this.properties = properties;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body,
                                        ClientHttpRequestExecution execution) throws IOException {
        String secret = properties.requiredSecret();
        String userId = request.getHeaders().getFirst(InternalRequestSigner.USER_ID);
        String adminId = request.getHeaders().getFirst(InternalRequestSigner.ADMIN_ID);
        String merchantId = request.getHeaders().getFirst(InternalRequestSigner.MERCHANT_ID);
        String merchantShopId = request.getHeaders().getFirst(InternalRequestSigner.MERCHANT_SHOP_ID);
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String signature = InternalRequestSigner.sign(secret, request.getMethod().name(),
                request.getURI().getPath(), timestamp, nonce,
                userId, adminId, merchantId, merchantShopId);
        request.getHeaders().set(InternalRequestSigner.TIMESTAMP, timestamp);
        request.getHeaders().set(InternalRequestSigner.NONCE, nonce);
        request.getHeaders().set(InternalRequestSigner.SIGNATURE, signature);
        return execution.execute(request, body);
    }
}
