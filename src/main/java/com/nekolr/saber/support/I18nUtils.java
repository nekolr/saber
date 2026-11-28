package com.nekolr.saber.support;

import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

/**
 * 国际化消息工具
 */
@Component
@RequiredArgsConstructor
public class I18nUtils {

    private final MessageSource messageSource;

    /**
     * 获取消息，找不到对应编码时回退返回编码本身而非空字符串
     *
     * @param code 消息编码
     */
    public String getMessage(@Nullable String code) {
        return this.getMessage(code, null);
    }

    /**
     * 获取消息
     *
     * @param code 消息编码
     * @param args 参数值
     */
    public String getMessage(@Nullable String code, Object @Nullable [] args) {
        if (code == null || code.isBlank()) {
            return "";
        }
        return this.getMessage(code, args, code);
    }

    /**
     * 获取消息
     *
     * @param code           消息编码
     * @param args           参数值
     * @param defaultMessage 默认消息值
     */
    public String getMessage(@Nullable String code, Object @Nullable [] args, String defaultMessage) {
        if (code == null || code.isBlank()) {
            return defaultMessage;
        }
        String resolved = messageSource.getMessage(code, args, defaultMessage, LocaleContextHolder.getLocale());
        return resolved != null ? resolved : defaultMessage;
    }
}
