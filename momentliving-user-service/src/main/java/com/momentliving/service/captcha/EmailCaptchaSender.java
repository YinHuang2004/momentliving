package com.momentliving.service.captcha;

import com.momentliving.exception.BadRequestException;
import com.momentliving.utils.RegexUtils;
import com.momentliving.vo.CaptchaVO;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * 邮箱渠道：SMTP 真发，验证码不下发前端（code=null），前端展示"已发送"即可。
 */
@Component
@Slf4j
public class EmailCaptchaSender extends AbstractCaptchaSender {

    @Resource
    private JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String mailFrom;

    @Override
    public String channel() {
        return "email";
    }

    @Override
    protected void checkFormat(String target) {
        if (RegexUtils.isEmailInvalid(target)) {
            throw new BadRequestException("邮箱格式错误");
        }
    }

    @Override
    protected CaptchaVO doSend(String target, String code) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(mailFrom);
        message.setTo(target);
        message.setSubject("【一刻生活】登录验证码");
        message.setText("您的登录验证码是：" + code + "，2 分钟内有效。如非本人操作请忽略。");
        mailSender.send(message);
        log.info("验证码已发送至邮箱：{}", target);
        return new CaptchaVO();
    }
}
