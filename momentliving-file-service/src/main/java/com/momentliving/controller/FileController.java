package com.momentliving.controller;

import com.momentliving.result.Result;
import com.momentliving.service.ImageStorage;
import com.momentliving.service.MultipartUploadService;
import com.momentliving.utils.ImageSignatureValidator;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Set;

/**
 * 统一文件服务接口
 *
 * POST   /file/upload?dir=blogs|shops|avatars|icons|vouchers|reviews  上传
 * DELETE /file/delete?url=xxx                                         删除
 *
 * 安全校验：目录白名单 + 图片后缀白名单 + 文件头魔数 + 文件名清洗；单请求大小由 Nacos 配置限制。
 */
@Slf4j
@RestController
public class FileController {

    /** 允许的业务目录白名单（防止任意路径穿越到 OSS 其他目录） */
    private static final Set<String> ALLOWED_DIRS = Set.of(
            "blogs", "shops", "avatars", "icons", "vouchers", "reviews"
    );

    /** 允许的图片后缀白名单（SVG 禁止：可内嵌 JavaScript 导致 XSS） */
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            "jpg", "jpeg", "png", "webp", "gif", "bmp"
    );

    @Resource
    private ImageStorage imageStorage;

    @Resource
    private MultipartUploadService multipartUploadService;

    /**
     * 通用上传：POST /file/upload?dir=blogs （form-data: file）
     */
    @PostMapping("/file/upload")
    public Result<String> upload(@RequestParam("file") MultipartFile file,
                                 @RequestParam(value = "dir", defaultValue = "blogs") String dir) {
        if (file == null || file.isEmpty()) {
            return Result.error("文件不能为空");
        }
        String safeDir = checkDir(dir);
        String extension = getSafeExtension(file.getOriginalFilename());
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            return Result.error("不支持的文件类型: " + extension + "，允许: " + ALLOWED_EXTENSIONS);
        }
        ImageSignatureValidator.validate(file);
        String url = imageStorage.upload(file, safeDir, owner());
        log.debug("文件上传成功: dir={}, ext={}, url={}", safeDir, extension, url);
        return Result.success(url);
    }

    /**
     * 通用删除：DELETE /file/delete?url=xxx
     */
    @DeleteMapping("/file/delete")
    public Result<Void> delete(@RequestParam("url") String url) {
        if (url == null || url.isBlank()) {
            return Result.error("url 不能为空");
        }
        imageStorage.delete(url, owner());
        return Result.success();
    }

    /** 初始化 OSS Multipart；固定 8MB 分片，现有 10MB 单文件限制即单分片上限。 */
    @PostMapping("/file/multipart/init")
    public Result<MultipartUploadService.InitResult> initMultipart(
            @RequestBody MultipartUploadService.InitCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("分片上传参数不能为空");
        }
        checkDir(command.dir());
        String extension = getSafeExtension(command.filename());
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的文件类型: " + extension);
        }
        return Result.success(multipartUploadService.init(command, owner()));
    }

    @PostMapping("/file/multipart/{sessionId}/part")
    public Result<MultipartUploadService.UploadedPart> uploadPart(
            @PathVariable String sessionId,
            @RequestParam int partNumber,
            @RequestParam String partHash,
            @RequestPart("chunk") MultipartFile chunk) {
        return Result.success(multipartUploadService.uploadPart(sessionId, partNumber, partHash, chunk, owner()));
    }

    @GetMapping("/file/multipart/{sessionId}/parts")
    public Result<java.util.List<MultipartUploadService.UploadedPart>> uploadedParts(@PathVariable String sessionId) {
        return Result.success(multipartUploadService.uploadedParts(sessionId, owner()));
    }

    @PostMapping("/file/multipart/{sessionId}/complete")
    public Result<MultipartUploadService.CompleteResult> completeMultipart(@PathVariable String sessionId) {
        return Result.success(multipartUploadService.complete(sessionId, owner()));
    }

    @DeleteMapping("/file/multipart/{sessionId}")
    public Result<Void> abortMultipart(@PathVariable String sessionId) {
        multipartUploadService.abort(sessionId, owner());
        return Result.success();
    }

    /** 校验业务目录白名单，防止 dir 传入 ../../ 等路径穿越 */
    private String checkDir(String dir) {
        if (!ALLOWED_DIRS.contains(dir)) {
            throw new IllegalArgumentException("非法的业务目录: " + dir + "，允许值: " + ALLOWED_DIRS);
        }
        return dir;
    }

    /** 从原始文件名提取安全后缀（小写、去空格、防路径穿越） */
    private String getSafeExtension(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return "";
        }
        // 取最后一个 . 之后的部分，防止 a.b.c.png 取错；去目录分隔符防穿越
        int dotIndex = originalFilename.lastIndexOf('.');
        if (dotIndex < 0 || dotIndex == originalFilename.length() - 1) {
            return "";
        }
        return originalFilename.substring(dotIndex + 1).trim().toLowerCase()
                .replaceAll("[\\\\/]", "");
    }

    private String owner() {
        String admin = currentHeader("X-Admin-Id");
        if (admin != null) return "A:" + admin;
        String merchant = currentHeader("X-Merchant-Id");
        if (merchant != null) return "M:" + merchant;
        String user = currentHeader("X-User-Id");
        if (user != null) return "U:" + user;
        return "S:INTERNAL";
    }

    private String currentHeader(String name) {
        jakarta.servlet.http.HttpServletRequest request =
                ((org.springframework.web.context.request.ServletRequestAttributes)
                        org.springframework.web.context.request.RequestContextHolder.currentRequestAttributes()).getRequest();
        String value = request.getHeader(name);
        return value == null || value.isBlank() ? null : value;
    }
}
