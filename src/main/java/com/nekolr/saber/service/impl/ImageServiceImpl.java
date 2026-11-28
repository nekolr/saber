package com.nekolr.saber.service.impl;

import com.nekolr.saber.dao.ImageRepository;
import com.nekolr.saber.entity.IdSeq;
import com.nekolr.saber.entity.Image;
import com.nekolr.saber.exception.BadRequestException;
import com.nekolr.saber.service.IdSeqService;
import com.nekolr.saber.service.ImageService;
import com.nekolr.saber.service.StorageService;
import com.nekolr.saber.service.dto.UserDTO;
import com.nekolr.saber.service.mapper.UserMapper;
import com.nekolr.saber.support.ContextHolder;
import com.nekolr.saber.support.I18nUtils;
import com.nekolr.saber.util.FileTypeUtil;
import com.nekolr.saber.util.SvgSanitizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.hashids.Hashids;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "image")
public class ImageServiceImpl implements ImageService {

    private static final Map<String, String> ALLOWED_CONTENT_TYPES = Map.ofEntries(
            Map.entry("jpg", "image/jpeg"),
            Map.entry("png", "image/png"),
            Map.entry("gif", "image/gif"),
            Map.entry("webp", "image/webp"),
            Map.entry("bmp", "image/bmp"),
            Map.entry("tif", "image/tiff"),
            Map.entry("ico", "image/x-icon"),
            Map.entry("avif", "image/avif"),
            Map.entry("heic", "image/heic"),
            Map.entry("svg", "image/svg+xml")
    );

    private final Hashids hashids;
    private final I18nUtils i18nUtils;
    private final UserMapper userMapper;
    private final IdSeqService idSeqService;
    private final ContextHolder contextHolder;
    private final StorageService storageService;
    private final ImageRepository imageRepository;

    @Override
    @CacheEvict(allEntries = true)
    public String saveImage(MultipartFile image) {
        this.validateImageFile(image);
        UserDTO currentUser = contextHolder.getRequiredCurrentUser();
        String originName = sanitizeOriginName(image.getOriginalFilename());

        String shortName = null;
        try (BufferedInputStream inputStream = new BufferedInputStream(image.getInputStream())) {
            String suffix = detectAllowedSuffix(inputStream);
            String contentType = ALLOWED_CONTENT_TYPES.get(suffix);

            InputStream uploadStream = inputStream;
            long uploadSize = image.getSize();

            // 保留 SVG 支持的同时进行严格 XXE / XSS 消毒
            if ("svg".equals(suffix)) {
                byte[] sanitizedSvg = sanitizeSvg(inputStream.readAllBytes());
                uploadStream = new ByteArrayInputStream(sanitizedSvg);
                uploadSize = sanitizedSvg.length;
            }

            // 生成唯一序列值和文件名（短事务，不将文件 I/O 包进数据库事务）
            Long id = idSeqService.save(new IdSeq()).getId();
            String filename = this.generateFilename(id, suffix);

            // 上传文件
            shortName = storageService.upload(uploadStream, filename, contentType, uploadSize);

            // 持久化文件元数据，失败时补偿清理磁盘文件防止孤儿文件
            try {
                saveImageEntity(id, originName, shortName, uploadSize, currentUser);
            } catch (RuntimeException e) {
                cleanupUploadedFile(shortName);
                throw e;
            }

            return shortName;
        } catch (BadRequestException e) {
            throw e;
        } catch (IOException e) {
            if (shortName != null) {
                cleanupUploadedFile(shortName);
            }
            throw new RuntimeException(i18nUtils.getMessage("exception.file.upload_failed"), e);
        }
    }

    @Override
    @CacheEvict(allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public void deleteImage(Long id) {
        if (id == null) {
            throw new BadRequestException(i18nUtils.getMessage("exception.request.bad_request"));
        }
        UserDTO currentUser = contextHolder.getRequiredCurrentUser();
        Image image = imageRepository.findByIdAndUserIdAndDeletedFalse(id, currentUser.getId())
                .orElseThrow(() -> new BadRequestException(
                        i18nUtils.getMessage("exception.file.not_found"), HttpStatus.NOT_FOUND));
        // 逻辑删除
        image.setDeleted(true);
        imageRepository.save(image);
    }

    private String detectAllowedSuffix(BufferedInputStream markSupportStream) throws IOException {
        markSupportStream.mark(FileTypeUtil.HEADER_READ_LIMIT);
        String suffix = FileTypeUtil.getImageType(markSupportStream);
        markSupportStream.reset();

        if (StringUtils.isBlank(suffix) || !ALLOWED_CONTENT_TYPES.containsKey(suffix)) {
            throw new BadRequestException(i18nUtils.getMessage("exception.file.type_not_allowed"));
        }
        return suffix;
    }

    private byte[] sanitizeSvg(byte[] rawBytes) {
        try {
            return SvgSanitizer.sanitize(rawBytes);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(i18nUtils.getMessage("exception.file.invalid_svg"));
        }
    }

    private String generateFilename(Long id, String suffix) {
        String filename = hashids.encode(id);
        if (StringUtils.isNotBlank(suffix)) {
            filename = filename + "." + suffix;
        }
        return filename;
    }

    private void validateImageFile(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw new BadRequestException(i18nUtils.getMessage("exception.file.empty"));
        }
        if (image.getSize() <= 0) {
            throw new BadRequestException(i18nUtils.getMessage("exception.file.size_invalid"));
        }
    }

    private String sanitizeOriginName(String rawName) {
        if (StringUtils.isBlank(rawName)) {
            return "image";
        }
        String normalized = rawName.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        baseName = baseName.trim();
        if (baseName.isEmpty()) {
            return "image";
        }
        return baseName.length() > 255 ? baseName.substring(0, 255) : baseName;
    }

    private void saveImageEntity(Long id, String originName, String shortName, Long size, UserDTO currentUser) {
        Image entity = new Image();
        entity.setId(id);
        entity.setOriginName(originName);
        entity.setDeleted(false);
        entity.setShortName(shortName);
        entity.setSize(size);
        entity.setUser(userMapper.toEntity(currentUser));
        imageRepository.save(entity);
    }

    private void cleanupUploadedFile(String shortName) {
        try {
            storageService.delete(shortName);
        } catch (Exception ex) {
            log.warn("Failed to clean up uploaded file '{}': {}", shortName, ex.getMessage());
        }
    }
}
