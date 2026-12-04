package com.momentliving.service.captcha;

import com.momentliving.constant.RedisConstants;
import com.momentliving.exception.BadRequestException;
import com.momentliving.utils.RegexUtils;
import com.momentliving.vo.CaptchaVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

/**
 * 手机号渠道：演示模式（未接短信服务商），验证码直接返回前端展示 + 日志留痕。
 * 过期由 Redis TTL 保证（LOGIN_CODE_TTL 分钟），前端按 expireSeconds 做过期倒计时。
 */
@Component
@Slf4j
public class PhoneCaptchaSender extends AbstractCaptchaSender {

    @Value("${momentliving.captcha.phone-demo-enabled:false}")
    private boolean phoneDemoEnabled;

    @Override
    public String channel() {
        return "phone";
    }

    @Override
    protected void checkFormat(String target) {
        if (RegexUtils.isPhoneInvalid(target)) {
            throw new BadRequestException("手机号格式错误");
        }
    }

    @Override
    protected CaptchaVO doSend(String target, String code) {
        if (!phoneDemoEnabled) {
            throw new com.momentliving.exception.BadRequestException("短信服务未配置，请使用邮箱验证码登录");
        }
        log.warn("手机号验证码演示模式已启用，仅允许本地开发环境使用，phone={}",
                target.replaceAll("(\\d{3})\\d{4}(\\d{4})", "$1****$2"));
        return CaptchaVO.builder()
                .code(code)
                .expireSeconds(RedisConstants.LOGIN_CODE_TTL * 60)
                .build();
    }
}
