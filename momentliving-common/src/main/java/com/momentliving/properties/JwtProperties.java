package com.momentliving.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "momentliving.jwt")
@Data
/** JWT 配置属性(前缀 momentliving.jwt):双 Token 独立签名密钥、有效期、请求头名称 */
public class JwtProperties {

    /**
     * Access Token 密钥：只用于业务请求、管理端和商家端短期令牌。
     */
    private String accessSecret;

    /**
     * Refresh Token 密钥：只允许用户刷新接口使用，避免长效令牌冒充 Access Token。
     */
    private String refreshSecret;

    /**
     * Access Token 有效期（单位：分钟）
     */
    private Long accessTokenTtl;

    /**
     * Refresh Token 有效期（单位：天）
     */
    private Long refreshTokenTtl;

    /**
     * Token 在请求头中的名称（如：Authorization）
     */
    private String tokenName;
}
