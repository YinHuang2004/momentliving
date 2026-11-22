package com.momentliving.service.captcha;

import com.momentliving.vo.CaptchaVO;

/**
 * 验证码渠道策略：一种发送渠道一个实现类，由 CaptchaSendService 按 channel 路由。
 * 新增渠道（如真短信）= 新增一个实现类，防刷/生成/存储零改动。
 */
public interface CaptchaSender {

    /** 渠道标识（路由 key）：email / phone */
    String channel();

    /** 发送验证码，返回给前端的下发结果（邮箱渠道 code 为 null，手机演示渠道直接返回验证码） */
    CaptchaVO send(String target);
}
