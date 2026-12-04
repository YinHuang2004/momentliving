package com.momentliving.service;

import com.aliyun.oss.model.PartETag;
import com.momentliving.utils.ImageSignatureValidator;
import com.momentliving.utils.OssUtil;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** OSS Multipart Upload：8MB 分片、分片 SHA-256 + 清单根 Hash、断点续传、秒传与过期清理。 */
@Service
public class MultipartUploadService {
    public static final long PART_SIZE = 8L * 1024 * 1024;
    private static final Duration SESSION_TTL = Duration.ofHours(25);
    private static final long EXPIRE_SECONDS = Duration.ofHours(24).toSeconds();
    private static final String SESSION_PREFIX = "file:multipart:";
    private static final String EXPIRES_KEY = "file:multipart:expires";
    private static final String DEDUP_PREFIX = "file:dedup:";
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");

    private final StringRedisTemplate redisTemplate;
    private final OssUtil ossUtil;
    private final FileOwnershipService ownershipService;

    public MultipartUploadService(StringRedisTemplate redisTemplate, OssUtil ossUtil,
                                  FileOwnershipService ownershipService) {
        this.redisTemplate = redisTemplate;
        this.ossUtil = ossUtil;
        this.ownershipService = ownershipService;
    }

    public InitResult init(InitCommand command, String owner) {
        validateInit(command);
        String normalizedHash = command.fileHash().toLowerCase();
        String existed = redisTemplate.opsForValue().get(dedupKey(owner, normalizedHash, command.fileSize()));
        if (existed != null && !existed.isBlank()) {
            return new InitResult(true, null, PART_SIZE, command.totalParts(), existed);
        }

        String sessionId = UUID.randomUUID().toString().replace("-", "");
        String objectKey = ossUtil.generateObjectKey(command.filename(), command.dir());
        String uploadId = ossUtil.initiateMultipart(objectKey);
        Map<String, String> session = new HashMap<>();
        session.put("uploadId", uploadId);
        session.put("objectKey", objectKey);
        session.put("owner", owner);
        session.put("fileHash", normalizedHash);
        session.put("fileSize", Long.toString(command.fileSize()));
        session.put("totalParts", Integer.toString(command.totalParts()));
        session.put("filename", command.filename());
        redisTemplate.<String, String>opsForHash().putAll(sessionKey(sessionId), session);
        touch(sessionId);
        return new InitResult(false, sessionId, PART_SIZE, command.totalParts(), null);
    }

    public UploadedPart uploadPart(String sessionId, int partNumber, String expectedHash,
                                   MultipartFile chunk, String owner) {
        Map<Object, Object> session = requireSession(sessionId, owner);
        int totalParts = integer(session, "totalParts");
        if (partNumber < 1 || partNumber > totalParts) {
            throw new IllegalArgumentException("非法分片编号");
        }
        if (chunk == null || chunk.isEmpty() || chunk.getSize() > PART_SIZE) {
            throw new IllegalArgumentException("分片不能为空且不能超过 8MB");
        }
        long declaredSize = Long.parseLong(value(session, "fileSize"));
        long expectedSize = partNumber < totalParts
                ? PART_SIZE : declaredSize - PART_SIZE * (totalParts - 1L);
        if (chunk.getSize() != expectedSize) {
            throw new IllegalArgumentException("分片大小与 8MB 切片规则不一致");
        }
        if (expectedHash == null || !SHA256.matcher(expectedHash).matches()) {
            throw new IllegalArgumentException("partHash 必须是 SHA-256 十六进制字符串");
        }
        if (partNumber == 1) {
            ImageSignatureValidator.validate(chunk);
        }
        String actualHash = sha256(chunk);
        if (!actualHash.equalsIgnoreCase(expectedHash)) {
            throw new IllegalArgumentException("分片 SHA-256 校验失败");
        }

        String objectKey = value(session, "objectKey");
        String uploadId = value(session, "uploadId");
        try (InputStream input = chunk.getInputStream()) {
            PartETag part = ossUtil.uploadPart(objectKey, uploadId, partNumber, input, chunk.getSize());
            String prefix = "part." + partNumber + ".";
            redisTemplate.<String, String>opsForHash().put(sessionKey(sessionId), prefix + "etag", part.getETag());
            redisTemplate.<String, String>opsForHash().put(sessionKey(sessionId), prefix + "hash", actualHash);
            redisTemplate.<String, String>opsForHash().put(sessionKey(sessionId), prefix + "size",
                    Long.toString(chunk.getSize()));
            touch(sessionId);
            return new UploadedPart(partNumber, actualHash, part.getETag(), chunk.getSize());
        } catch (IOException e) {
            throw new IllegalStateException("读取分片失败", e);
        }
    }

    public List<UploadedPart> uploadedParts(String sessionId, String owner) {
        Map<Object, Object> session = requireSession(sessionId, owner);
        int total = integer(session, "totalParts");
        List<UploadedPart> result = new ArrayList<>();
        for (int number = 1; number <= total; number++) {
            String prefix = "part." + number + ".";
            Object etag = session.get(prefix + "etag");
            if (etag != null) {
                result.add(new UploadedPart(number, String.valueOf(session.get(prefix + "hash")),
                        String.valueOf(etag), Long.parseLong(String.valueOf(session.get(prefix + "size")))));
            }
        }
        return result;
    }

    public CompleteResult complete(String sessionId, String owner) {
        Map<Object, Object> session = requireSession(sessionId, owner);
        int total = integer(session, "totalParts");
        List<PartETag> parts = new ArrayList<>(total);
        List<String> orderedPartHashes = new ArrayList<>(total);
        long uploadedSize = 0;
        for (int number = 1; number <= total; number++) {
            String prefix = "part." + number + ".";
            Object etag = session.get(prefix + "etag");
            Object size = session.get(prefix + "size");
            if (etag == null || size == null) {
                throw new IllegalArgumentException("仍有分片未上传: " + number);
            }
            parts.add(new PartETag(number, String.valueOf(etag)));
            uploadedSize += Long.parseLong(String.valueOf(size));
            orderedPartHashes.add(String.valueOf(session.get(prefix + "hash")));
        }
        long declaredSize = Long.parseLong(value(session, "fileSize"));
        if (uploadedSize != declaredSize) {
            throw new IllegalArgumentException("分片总大小与声明文件大小不一致");
        }
        String verifiedFileHash = manifestHash(orderedPartHashes);
        if (!verifiedFileHash.equals(value(session, "fileHash"))) {
            throw new IllegalArgumentException("文件分片根 Hash 校验失败");
        }
        String objectKey = value(session, "objectKey");
        String url = ossUtil.completeMultipart(objectKey, value(session, "uploadId"), parts);
        ownershipService.record(objectKey, owner);
        redisTemplate.opsForValue().set(
                dedupKey(owner, value(session, "fileHash"), declaredSize), url, Duration.ofDays(3650));
        removeSession(sessionId);
        return new CompleteResult(url, value(session, "fileHash"), declaredSize);
    }

    public void abort(String sessionId, String owner) {
        Map<Object, Object> session = requireSession(sessionId, owner);
        ossUtil.abortMultipart(value(session, "objectKey"), value(session, "uploadId"));
        removeSession(sessionId);
    }

    @Scheduled(fixedDelayString = "${momentliving.file.multipart-cleanup-ms:900000}")
    public void cleanupExpired() {
        long now = Instant.now().getEpochSecond();
        Set<String> expired = redisTemplate.opsForZSet().rangeByScore(EXPIRES_KEY, 0, now);
        if (expired == null) return;
        for (String sessionId : expired) {
            Map<Object, Object> session = redisTemplate.opsForHash().entries(sessionKey(sessionId));
            try {
                if (!session.isEmpty()) {
                    ossUtil.abortMultipart(value(session, "objectKey"), value(session, "uploadId"));
                }
            } finally {
                removeSession(sessionId);
            }
        }
    }

    private void validateInit(InitCommand command) {
        if (command == null || command.filename() == null || command.filename().isBlank()) {
            throw new IllegalArgumentException("文件名不能为空");
        }
        if (command.fileSize() <= 0 || command.fileHash() == null || !SHA256.matcher(command.fileHash()).matches()) {
            throw new IllegalArgumentException("文件大小或 SHA-256 不合法");
        }
        long expectedParts = (command.fileSize() + PART_SIZE - 1) / PART_SIZE;
        if (command.totalParts() != expectedParts || expectedParts > 10_000) {
            throw new IllegalArgumentException("分片数量与 8MB 分片规则不一致");
        }
        if (command.dir() == null || command.dir().isBlank()) {
            throw new IllegalArgumentException("业务目录不能为空");
        }
    }

    private Map<Object, Object> requireSession(String sessionId, String owner) {
        Map<Object, Object> session = redisTemplate.opsForHash().entries(sessionKey(sessionId));
        if (session.isEmpty()) throw new IllegalArgumentException("分片上传会话不存在或已过期");
        if (!owner.equals(value(session, "owner"))) throw new IllegalArgumentException("无权操作该上传会话");
        return session;
    }

    private void touch(String sessionId) {
        redisTemplate.expire(sessionKey(sessionId), SESSION_TTL);
        redisTemplate.opsForZSet().add(EXPIRES_KEY, sessionId,
                Instant.now().getEpochSecond() + EXPIRE_SECONDS);
    }

    private void removeSession(String sessionId) {
        redisTemplate.delete(sessionKey(sessionId));
        redisTemplate.opsForZSet().remove(EXPIRES_KEY, sessionId);
    }

    private String sha256(MultipartFile file) {
        try (InputStream input = file.getInputStream()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) >= 0) digest.update(buffer, 0, read);
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception e) {
            throw new IllegalStateException("分片 Hash 计算失败", e);
        }
    }

    /**
     * 客户端与服务端共同使用的文件清单根 Hash：
     * SHA-256(part1Hash + ":" + part2Hash + ":" + ... + ":")。
     * 它用于在不把已上传分片重新下载回应用服务器的前提下，校验分片集合、顺序和完整性；
     * 不是对原文件字节直接计算的普通 SHA-256。
     */
    static String manifestHash(List<String> orderedPartHashes) {
        StringBuilder manifest = new StringBuilder(orderedPartHashes.size() * 65);
        for (String partHash : orderedPartHashes) {
            if (partHash == null || !SHA256.matcher(partHash).matches()) {
                throw new IllegalArgumentException("分片 Hash 清单不合法");
            }
            manifest.append(partHash.toLowerCase()).append(':');
        }
        return sha256(manifest.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (Exception e) {
            throw new IllegalStateException("文件 Hash 计算失败", e);
        }
    }

    private String sessionKey(String id) { return SESSION_PREFIX + id; }
    private String dedupKey(String owner, String hash, long size) {
        return DEDUP_PREFIX + owner + ":" + hash + ":" + size;
    }
    private String value(Map<Object, Object> map, String key) { return String.valueOf(map.get(key)); }
    private int integer(Map<Object, Object> map, String key) { return Integer.parseInt(value(map, key)); }

    /** fileHash 是按分片序拼接 SHA-256 后再计算的清单根 Hash，不是原文件字节 Hash。 */
    public record InitCommand(String filename, String dir, long fileSize, String fileHash, int totalParts) {}
    public record InitResult(boolean instant, String sessionId, long partSize, int totalParts, String url) {}
    public record UploadedPart(int partNumber, String partHash, String etag, long size) {}
    public record CompleteResult(String url, String fileHash, long fileSize) {}
}
