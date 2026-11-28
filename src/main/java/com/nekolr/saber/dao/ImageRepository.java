package com.nekolr.saber.dao;

import com.nekolr.saber.entity.Image;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

@NullMarked
public interface ImageRepository extends JpaRepository<Image, Long> {

    /**
     * 分页查询指定用户未删除的图片
     */
    Page<Image> findByUserIdAndDeletedFalse(Long userId, Pageable pageable);

    /**
     * 按图片 ID 与用户 ID 分页查询未删除的图片
     */
    Page<Image> findByIdAndUserIdAndDeletedFalse(Long id, Long userId, Pageable pageable);

    /**
     * 查询指定用户拥有的未删除图片
     */
    Optional<Image> findByIdAndUserIdAndDeletedFalse(Long id, Long userId);
}
