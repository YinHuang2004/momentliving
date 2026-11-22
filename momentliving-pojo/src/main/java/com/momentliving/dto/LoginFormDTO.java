package com.momentliving.dto;

import lombok.Data;

/** 用户登录入参 DTO：loginType 指定登录方式（password/phone/email），字段按方式选传 */
@Data
public class LoginFormDTO {
    /** 登录方式：password | phone | email（必传） */
    private String loginType;
    /** 密码登录专用：手机号或邮箱 */
    private String account;
    /** 密码登录专用 */
    private String password;
    /** 手机验证码登录 */
    private String phone;
    /** 邮箱验证码登录 */
    private String email;
    /** 验证码（手机/邮箱验证码登录） */
    private String code;
}