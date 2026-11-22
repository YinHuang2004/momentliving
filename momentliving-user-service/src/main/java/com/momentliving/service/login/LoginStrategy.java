package com.momentliving.service.login;

import com.momentliving.dto.LoginFormDTO;
import com.momentliving.entity.User;

/**
 * 登录策略 SPI：一种登录方式一个实现类，由 UserServiceImpl 按 loginType 路由。
 * 职责边界：实现类只负责"认证"（校验凭证并返回用户，必要时自动注册）；
 * 双 Token 签发、写 Redis 登录态是所有登录方式的公共收尾，留在 UserServiceImpl.buildLoginVO。
 */
public interface LoginStrategy {

    /** 本策略支持的登录方式（路由 key） */
    LoginType supportType();

    /** 校验凭证，返回登录用户（不存在则自动注册）。校验失败直接抛异常 */
    User authenticate(LoginFormDTO dto);
}