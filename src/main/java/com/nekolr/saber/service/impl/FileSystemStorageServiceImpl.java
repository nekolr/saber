package com.nekolr.saber.service.impl;

import com.nekolr.saber.config.StorageProperties;
import com.nekolr.saber.service.StorageService;
import com.nekolr.saber.util.DateUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;

/**
 * 只操作文件系统
 *
 * @author nekolr
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "storage.type", havingValue = "filesystem")
public class FileSystemStorageServiceImpl implements StorageService {

    private final StorageProperties storageProperties;

    @Override
    public String upload(InputStream in, String filename, String contentType, long length) throws IOException {
        // 单次捕获日期，避免跨午夜导致磁盘目录与返回 URL 不一致
        LocalDate today = LocalDate.now();
        Path rootDir = resolveRootDir();
        Path parentDir = rootDir.resolve(DateUtils.formatSaveDate(today)).normalize();
        if (!parentDir.startsWith(rootDir)) {
            throw new IllegalArgumentException("Invalid storage parent path");
        }
        Files.createDirectories(parentDir);

        Path targetPath = parentDir.resolve(filename).normalize();
        if (!targetPath.startsWith(parentDir)) {
            throw new IllegalArgumentException("Invalid filename: " + filename);
        }
        Files.copy(in, targetPath);
        return DateUtils.formatUrlDate(today) + "/" + filename;
    }

    @Override
    public void delete(String filename) {
        if (filename == null || filename.isBlank()) {
            return;
        }
        Path rootDir = resolveRootDir();
        Path targetPath = rootDir.resolve(filename).normalize();
        if (!targetPath.startsWith(rootDir) || targetPath.equals(rootDir) || Files.isDirectory(targetPath)) {
            log.warn("Blocked invalid delete target: {}", filename);
            return;
        }
        try {
            Files.deleteIfExists(targetPath);
        } catch (IOException e) {
            log.warn("Failed to delete file '{}': {}", targetPath, e.getMessage());
        }
    }

    private Path resolveRootDir() {
        return Paths.get(storageProperties.getFilesystem().getImgFolder()).toAbsolutePath().normalize();
    }
}
