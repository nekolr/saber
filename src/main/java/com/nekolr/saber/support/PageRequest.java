package com.nekolr.saber.support;

import lombok.Getter;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;

/**
 * 分页请求
 */
@Getter
public class PageRequest {

    public static final int DEFAULT_PAGE = 1;
    public static final int DEFAULT_SIZE = 10;
    public static final int MAX_SIZE = 100;

    /**
     * 页号，第一页为 1
     */
    private int page;

    /**
     * 每页记录数
     */
    private int size;

    /**
     * 排序列表
     */
    private final List<Sort.Order> sorts = new ArrayList<>();

    public PageRequest() {
        this.page = DEFAULT_PAGE;
        this.size = DEFAULT_SIZE;
    }

    public PageRequest(int page, int size) {
        this.setPage(page);
        this.setSize(size);
    }

    public void setPage(int page) {
        this.page = Math.max(page, 1);
    }

    public void setSize(int size) {
        if (size < 1) {
            this.size = 1;
        } else {
            this.size = Math.min(size, MAX_SIZE);
        }
    }

    /**
     * 添加一个升序排序
     */
    public void addAscOrder(String property) {
        sorts.add(new Sort.Order(Sort.Direction.ASC, property));
    }

    /**
     * 添加一个降序排序
     */
    public void addDescOrder(String property) {
        sorts.add(new Sort.Order(Sort.Direction.DESC, property));
    }

    /**
     * 生成 Pageable（未指定排序时默认按 ID 倒序）
     */
    public Pageable toPageable() {
        Sort sort = sorts.isEmpty() ? Sort.by(Sort.Direction.DESC, "id") : Sort.by(sorts);
        return org.springframework.data.domain.PageRequest.of(this.page - 1, this.size, sort);
    }
}
