package com.momentliving.security;

import com.momentliving.properties.InternalAuthProperties;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InternalRequestVerifierTest {
    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void feignPathRequiresSignatureAndNonceCannotReplay() {
        InternalAuthProperties properties = new InternalAuthProperties();
        properties.setEnabled(true);
        properties.setSecret(SECRET);
        properties.setMaxClockSkewSeconds(60);
        InternalRequestVerifier verifier = new InternalRequestVerifier(properties);

        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String nonce = "one-time-nonce";
        String signature = InternalRequestSigner.sign(
                SECRET, "GET", "/feign/voucher-order/1", timestamp, nonce,
                null, "9", null, null);
        Map<String, String> headers = Map.of(
                InternalRequestSigner.ADMIN_ID, "9",
                InternalRequestSigner.TIMESTAMP, timestamp,
                InternalRequestSigner.NONCE, nonce,
                InternalRequestSigner.SIGNATURE, signature);

        assertTrue(verifier.requiresVerification("/feign/voucher-order/1", headers::get));
        assertTrue(verifier.verify("GET", "/feign/voucher-order/1", headers::get));
        assertFalse(verifier.verify("GET", "/feign/voucher-order/1", headers::get));
    }
}
