package com.momentliving.utils;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.momentliving.properties.JwtProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Date;

@Component
/**
 * JWT 工具类:生成/解析 accessToken 与 refreshToken,
 * 供各服务登录签发 Token、拦截器解析用户身份使用。
 */
public class JwtUtils {

    public static final String ROLE_USER = "USER";
    public static final String ROLE_ADMIN = "ADMIN";
    public static final String ROLE_MERCHANT = "MERCHANT";

    /** 签发 accessToken,载入 userId,有效期按分钟计 */
    public static String createAccessToken(Long userId,Long accessTokenTtl,String secret) {
        return createAccessToken(userId, accessTokenTtl, secret, ROLE_USER);
    }

    /** 签发带账号域角色的 accessToken；角色只用于授权，不承担 Refresh/Access 类型区分。 */
    public static String createAccessToken(Long userId, Long accessTokenTtl, String secret, String role) {
        return JWT.create()
                .withClaim("userId", userId)
                .withClaim("role", role)
                .withExpiresAt(new Date(System.currentTimeMillis() + accessTokenTtl * 60 * 1000L))
                .sign(Algorithm.HMAC256(secret));
    }

    /** 签发 refreshToken,有效期按天计,用于换取新的 accessToken */
    public static String createRefreshToken(Long userId,Long refreshTokenTtl,String secret) {
        return JWT.create()
                .withClaim("userId", userId)
                .withExpiresAt(new Date(System.currentTimeMillis() + refreshTokenTtl * 24 * 60 * 60 * 1000L))
                .sign(Algorithm.HMAC256(secret));
    }

    /** 校验并解析 Token,取出 userId(签名或过期不合法会抛异常) */
    public static Long getUserId(String token,String secret) {
        DecodedJWT jwt = JWT.require(Algorithm.HMAC256(secret)).build().verify(token);
        return jwt.getClaim("userId").asLong();
    }

    /** Access Token 一次验签同时解析身份与角色，避免网关重复执行 HMAC。 */
    public static AccessIdentity getAccessIdentity(String token, String secret) {
        DecodedJWT jwt = JWT.require(Algorithm.HMAC256(secret)).build().verify(token);
        Long userId = jwt.getClaim("userId").asLong();
        String role = jwt.getClaim("role").asString();
        if (userId == null || role == null || role.isBlank()) {
            throw new IllegalArgumentException("Access Token 缺少身份或角色");
        }
        return new AccessIdentity(userId, role);
    }

    public record AccessIdentity(Long userId, String role) {
    }
}
