package com.momentliving.service.login;

import com.momentliving.exception.BadRequestException;

/**
 * 登录方式枚举：也是登录策略路由的 key。
 * 前端传小写（password/phone/email），of() 统一转大写匹配。
 */
public enum LoginType {
    PASSWORD, PHONE, EMAIL;

    public static LoginType of(String code) {
        if (code == null || code.isBlank()) {
            throw new BadRequestException("loginType 不能为空");
        }
        try {
            return LoginType.valueOf(code.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("不支持的登录方式: " + code);
        }
    }
}