package com.momentliving.service.captcha;

import cn.hutool.core.util.RandomUtil;
import com.momentliving.constant.RedisConstants;
import com.momentliving.exception.BadRequestException;
import com.momentliving.vo.CaptchaVO;
import jakarta.annotation.Resource;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.concurrent.TimeUnit;

/**
 * 模板方法骨架：格式校验 → 60s 间隔防刷 → 生成 → 存 Redis → 发送。
 * 流程固定（final），checkFormat / doSend 是两个钩子，由渠道子类填空。
 */
public abstract class AbstractCaptchaSender implements CaptchaSender {

    @Resource
    protected StringRedisTemplate stringRedisTemplate;

    @Override
    public final CaptchaVO send(String target) {
        // 1. 格式校验（钩子：渠道各自实现）
        checkFormat(target);
        // 2. 60 秒发送间隔防刷（setIfAbsent 原子抢锁，抢不到 = 间隔太短）
        Boolean ok = stringRedisTemplate.opsForValue().setIfAbsent(
                RedisConstants.LOGIN_CODE_INTERVAL_KEY + target, "1",
                RedisConstants.LOGIN_CODE_INTERVAL_TTL, TimeUnit.SECONDS);
        if (!Boolean.TRUE.equals(ok)) {
            throw new BadRequestException("验证码发送间隔过短，请稍后再试");
        }
        // 3. 生成 6 位验证码，存 Redis（LOGIN_CODE_TTL 分钟有效）
        String code = RandomUtil.randomNumbers(6);
        stringRedisTemplate.opsForValue().set(
                RedisConstants.LOGIN_CODE_KEY + target, code,
                RedisConstants.LOGIN_CODE_TTL, TimeUnit.MINUTES);
        // 4. 渠道差异化发送（钩子）
        return doSend(target, code);
    }

    protected abstract void checkFormat(String target);

    protected abstract CaptchaVO doSend(String target, String code);
}
