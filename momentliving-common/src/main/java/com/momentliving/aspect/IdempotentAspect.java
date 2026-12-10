package com.momentliving.aspect;

import com.momentliving.annotation.Idempotent;
import com.momentliving.context.UserHolder;
import com.momentliving.exception.IdempotentRejectedException;
import com.momentliving.vo.UserVO;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * {@link Idempotent} 的环绕切面：Redis {@code SET key 1 NX EX} 原子抢占幂等窗口。
 *
 * <p>装配条件 {@code @ConditionalOnBean(StringRedisTemplate.class)}：依赖为 provided，
 * 没有阻塞版 Redis（如 WebFlux 网关）的服务不会传递引入 starter，
 * 本切面在该类服务中自动跳过装配，注解不生效也不影响启动。
 *
 * <p>语义要点：
 * <ul>
 *   <li><strong>抢占即放行</strong>：第一个请求 SET NX 成功后进入业务；窗口内后续请求直接拒绝；</li>
 *   <li><strong>业务异常立即释放</strong>：业务抛异常时删除 key，用户修正后可马上重试，
 *       不必等 TTL 过期——窗口防的是「同一次操作的重复发起」，不是「操作失败后的重试」；</li>
 *   <li><strong>窗口外靠 DB 兜底</strong>：TTL 过期后的并发与重放由 CAS / 唯一索引兜底，
 *       本组件永远不做唯一防线。</li>
 * </ul>
 */
@Slf4j
@Aspect
@Component
@ConditionalOnBean(StringRedisTemplate.class)
public class IdempotentAspect {

    private static final String KEY_PREFIX = "idempotent:";

    private final StringRedisTemplate stringRedisTemplate;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer discoverer = new DefaultParameterNameDiscoverer();

    public IdempotentAspect(@Qualifier("stringRedisTemplate") StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Around("@annotation(idempotent)")
    public Object around(ProceedingJoinPoint pjp, Idempotent idempotent) throws Throwable {
        String key = buildKey(pjp, idempotent);
        Boolean acquired = stringRedisTemplate.opsForValue()
                .setIfAbsent(key, "1", Duration.ofSeconds(idempotent.ttlSeconds()));
        if (!Boolean.TRUE.equals(acquired)) {
            log.warn("幂等拦截：{} 重复请求命中窗口，key={}", idempotent.message(), key);
            throw new IdempotentRejectedException(idempotent.message());
        }
        try {
            return pjp.proceed();
        } catch (Throwable t) {
            // 业务失败立即释放窗口：允许用户修正后马上重试，不等 TTL
            stringRedisTemplate.delete(key);
            throw t;
        }
    }

    /** key = idempotent: + SpEL 求值（可引用 #参数名/#pN/#userId）；SpEL 为空则默认「类.方法:userId」。 */
    private String buildKey(ProceedingJoinPoint pjp, Idempotent idempotent) {
        MethodSignature signature = (MethodSignature) pjp.getSignature();
        String expression = idempotent.key();
        if (expression == null || expression.isBlank()) {
            UserVO user = UserHolder.getUser();
            Long userId = user == null ? null : user.getId();
            return KEY_PREFIX + signature.getDeclaringType().getSimpleName()
                    + "." + signature.getName() + ":" + userId;
        }
        StandardEvaluationContext context = new StandardEvaluationContext();
        String[] names = discoverer.getParameterNames(signature.getMethod());
        Object[] args = pjp.getArgs();
        if (names != null) {
            for (int i = 0; i < names.length && i < args.length; i++) {
                context.setVariable(names[i], args[i]);
            }
        }
        for (int i = 0; i < args.length; i++) {
            context.setVariable("p" + i, args[i]);
        }
        UserVO user = UserHolder.getUser();
        context.setVariable("userId", user == null ? null : user.getId());
        Expression expr = parser.parseExpression(expression);
        String value = expr.getValue(context, String.class);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("幂等 key SpEL 求值结果为空：" + expression);
        }
        return KEY_PREFIX + value;
    }
}
