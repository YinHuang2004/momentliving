package com.momentliving.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtUtilsTest {
    private static final String ACCESS_SECRET = "access-secret-at-least-thirty-two-characters";
    private static final String REFRESH_SECRET = "refresh-secret-at-least-thirty-two-characters";

    @Test
    void accessTokenCarriesRoleUsedByGatewayAuthorization() {
        String token = JwtUtils.createAccessToken(42L, 30L, ACCESS_SECRET, JwtUtils.ROLE_ADMIN);

        JwtUtils.AccessIdentity identity = JwtUtils.getAccessIdentity(token, ACCESS_SECRET);

        assertEquals(42L, identity.userId());
        assertEquals(JwtUtils.ROLE_ADMIN, identity.role());
    }

    @Test
    void refreshTokenCannotBeUsedAsAccessToken() {
        String refreshToken = JwtUtils.createRefreshToken(42L, 7L, REFRESH_SECRET);

        assertThrows(Exception.class,
                () -> JwtUtils.getAccessIdentity(refreshToken, ACCESS_SECRET));
    }

    @Test
    void accessTokenCannotBeVerifiedWithRefreshSecret() {
        String accessToken = JwtUtils.createAccessToken(42L, 30L, ACCESS_SECRET);

        assertThrows(Exception.class,
                () -> JwtUtils.getUserId(accessToken, REFRESH_SECRET));
    }
}
