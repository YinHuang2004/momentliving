package com.momentliving.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

/** OSS 对象归属索引：删除时按调用身份校验，管理员可接管历史文件。 */
@Service
public class FileOwnershipService {
    private static final String PREFIX = "file:owner:";
    private final StringRedisTemplate redisTemplate;

    public FileOwnershipService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void record(String objectKey, String owner) {
        redisTemplate.opsForValue().set(key(objectKey), owner, Duration.ofDays(3650));
    }

    public void requireOwner(String objectKey, String owner) {
        String stored = redisTemplate.opsForValue().get(key(objectKey));
        boolean admin = owner != null && owner.startsWith("A:");
        if ((stored == null && !admin) || (stored != null && !stored.equals(owner) && !admin)) {
            throw new IllegalArgumentException("无权删除其他身份上传的文件");
        }
    }

    public void remove(String objectKey) {
        redisTemplate.delete(key(objectKey));
    }

    private String key(String objectKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(objectKey.getBytes(StandardCharsets.UTF_8));
            return PREFIX + HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("文件归属键生成失败", e);
        }
    }
}
