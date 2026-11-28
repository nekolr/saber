package com.nekolr.saber.service.query;

import com.nekolr.saber.dao.ImageRepository;
import com.nekolr.saber.service.dto.ImageDTO;
import com.nekolr.saber.service.mapper.ImageMapper;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@NullMarked
@RequiredArgsConstructor
@CacheConfig(cacheNames = "image")
public class ImageQueryService {

    private final ImageMapper imageMapper;
    private final ImageRepository imageRepository;

    @Transactional(readOnly = true)
    @Cacheable(key = "'u:' + #userId + ':id:' + (#imageId != null ? #imageId : 'all') + ':p:' + #pageable.pageNumber + ':' + #pageable.pageSize + ':' + #pageable.sort")
    public Page<ImageDTO> queryAll(Long userId, @Nullable Long imageId, Pageable pageable) {
        if (imageId != null) {
            return imageRepository.findByIdAndUserIdAndDeletedFalse(imageId, userId, pageable)
                    .map(imageMapper::toDto);
        }
        return imageRepository.findByUserIdAndDeletedFalse(userId, pageable)
                .map(imageMapper::toDto);
    }
}
