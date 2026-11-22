package com.momentliving.service.captcha;

import cn.hutool.core.util.StrUtil;
import com.momentliving.constant.MessageConstant;
import com.momentliving.constant.RedisConstants;
import com.momentliving.exception.VerificationCodeException;
import jakarta.annotation.Resource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 登录/找回密码共用的验证码校验：取码 → 比对 → 用后即删，三步只写这一遍。
 * （此前这段逻辑在 loginByEmail / loginByPhone / resetPassword 里重复了三处）
 */
@Component
public class CaptchaService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /**
     * @param target 验证码归属：邮箱或手机号（Redis key 前缀 login:code:）
     */
    public void verifyAndConsume(String target, String inputCode) {
        if (StrUtil.isBlank(inputCode)) {
            throw new VerificationCodeException(MessageConstant.VERIFICATION_CODE_ERROR);
        }
        // GETDEL 原子取码并删除（getAndDelete）：
        // "先 get 比对、后 delete"两步之间并发请求可能都通过比对，防重放失效。
        // 代价：错误尝试也会消耗验证码（顺带防暴力枚举）；要保留"错码不消耗"语义就换 Lua。
        String cacheCode = stringRedisTemplate.opsForValue()
                .getAndDelete(RedisConstants.LOGIN_CODE_KEY + target);
        if (cacheCode == null) {
            // GETDEL 取不到 = 验证码已过期或已被使用
            throw new VerificationCodeException(MessageConstant.VERIFICATION_CODE_EXPIRED);
        }
        if (!cacheCode.equals(inputCode)) {
            throw new VerificationCodeException(MessageConstant.VERIFICATION_CODE_ERROR);
        }
    }
}