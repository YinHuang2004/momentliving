package com.momentliving.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 注解式幂等组件：拦截重复提交，同一业务操作在 {@link #ttlSeconds()} 窗口内只放行一次。
 *
 * <p>实现：AOP 环绕 + Redis {@code SET key 1 NX EX}（原子抢占），抢占失败抛出
 * {@link com.momentliving.exception.IdempotentRejectedException}（继承 BadRequestException，
 * 被各服务全局异常处理器统一转为失败 Result / 纯文本）。
 *
 * <p>典型用途是「用户主动操作的防连点」：普通券下单、优惠券领取等写接口，
 * 网络重试或双击会在毫秒级产生两个相同请求，先查后插的时间窗口拦不住。
 *
 * <p>与既有幂等防线的分工（面试口径）：
 * <ul>
 *   <li>本注解：短窗口内挡掉<strong>重复发起</strong>，省掉无效请求进入业务层；</li>
 *   <li>DB CAS 条件更新 / 唯一索引：最终防线，窗口外的并发与重放兜底，永不移除；</li>
 *   <li>第三方回调（支付宝）这类高价值幂等场景仍以 CAS 状态机为主，
 *       注解仅用于 mock 回调等辅助通道，不做唯一的钱上防线。</li>
 * </ul>
 *
 * <p>key 支持 SpEL（可引用 {@code #参数名} 或 {@code #p0} 风格参数，另注册了 {@code #userId}
 * 取当前登录用户）。留空则默认「类名.方法名 + 当前用户」，适合纯防连点场景。
 *
 * <p>模块依赖说明：本注解与切面位于 common，Redis 与 AspectJ 依赖均为 provided——
 * 使用方服务需自带 spring-boot-starter-data-redis 与 aspectjweaver，
 * 未引入的服务由 {@code IdempotentAspect} 的 {@code @ConditionalOnBean(StringRedisTemplate.class)}
 * 自动跳过装配，不影响启动。
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {

    /**
     * 幂等 key 的 SpEL 表达式（相对最终 key 自动加 {@code idempotent:} 前缀）。
     * 可用变量：方法参数（{@code #参数名} / {@code #p0}）与 {@code #userId}（当前登录用户，可能为 null）。
     * 示例：{@code "'order:buy:' + #userId + ':' + #voucherId"}。
     * 留空时默认使用「类简名.方法名:userId」。
     */
    String key() default "";

    /** 防重复窗口（秒）：窗口内同一 key 的后续请求直接拒绝；业务异常会立即释放，允许马上重试。 */
    long ttlSeconds() default 10;

    /** 抢占失败时给前端的提示文案。 */
    String message() default "请求处理中，请勿重复提交";
}
