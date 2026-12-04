package com.momentliving.utils;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** 不信任扩展名和客户端 Content-Type，按文件头识别项目允许的图片格式。 */
public final class ImageSignatureValidator {
    private ImageSignatureValidator() {
    }

    public static void validate(MultipartFile file) {
        try (InputStream input = file.getInputStream()) {
            validateHeader(input.readNBytes(12));
        } catch (IOException e) {
            throw new IllegalArgumentException("无法读取上传文件", e);
        }
    }

    public static void validateHeader(byte[] header) {
        boolean jpeg = header.length >= 3 && u(header[0]) == 0xff && u(header[1]) == 0xd8 && u(header[2]) == 0xff;
        boolean png = header.length >= 8 && u(header[0]) == 0x89 && header[1] == 'P' && header[2] == 'N' && header[3] == 'G';
        String ascii = new String(header, StandardCharsets.US_ASCII);
        boolean gif = ascii.startsWith("GIF87a") || ascii.startsWith("GIF89a");
        boolean bmp = ascii.startsWith("BM");
        boolean webp = header.length >= 12 && ascii.startsWith("RIFF") && ascii.substring(8, 12).equals("WEBP");
        if (!jpeg && !png && !gif && !bmp && !webp) {
            throw new IllegalArgumentException("文件内容不是受支持的图片格式");
        }
    }

    private static int u(byte value) {
        return value & 0xff;
    }
}
