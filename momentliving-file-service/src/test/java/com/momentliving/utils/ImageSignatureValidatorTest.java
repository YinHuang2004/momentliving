package com.momentliving.utils;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ImageSignatureValidatorTest {
    @Test
    void acceptsPngHeaderAndRejectsRenamedText() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};
        assertDoesNotThrow(() -> ImageSignatureValidator.validate(
                new MockMultipartFile("file", "ok.png", "image/png", png)));

        assertThrows(IllegalArgumentException.class, () -> ImageSignatureValidator.validate(
                new MockMultipartFile("file", "fake.png", "image/png", "not-an-image".getBytes())));
    }
}
