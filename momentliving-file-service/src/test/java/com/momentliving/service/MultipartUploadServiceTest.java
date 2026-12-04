package com.momentliving.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MultipartUploadServiceTest {
    @Test
    void manifestHashIsOrderSensitiveAndNormalizedToLowercase() {
        String first = "A".repeat(64);
        String second = "b".repeat(64);

        String normalized = MultipartUploadService.manifestHash(List.of(first, second));
        String lowerCase = MultipartUploadService.manifestHash(List.of(first.toLowerCase(), second));
        String reversed = MultipartUploadService.manifestHash(List.of(second, first));

        assertEquals(lowerCase, normalized);
        org.junit.jupiter.api.Assertions.assertNotEquals(normalized, reversed);
    }

    @Test
    void manifestRejectsMalformedPartHash() {
        assertThrows(IllegalArgumentException.class,
                () -> MultipartUploadService.manifestHash(List.of("not-a-sha256")));
    }
}
