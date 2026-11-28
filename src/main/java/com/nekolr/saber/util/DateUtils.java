package com.nekolr.saber.util;

import java.io.File;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

public class DateUtils {

    private static final DateTimeFormatter URL_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    /**
     * 格式化返回当前日期（URL 路径格式 yyyy/MM/dd）
     */
    public static String currentDate() {
        return formatUrlDate(LocalDate.now());
    }

    /**
     * 格式化指定日期为 URL 路径格式（yyyy/MM/dd）
     */
    public static String formatUrlDate(LocalDate date) {
        return date.format(URL_DATE_FORMATTER);
    }

    /**
     * 获取以当前日期为格式的文件路径
     */
    public static String currentSaveDate() {
        return formatSaveDate(LocalDate.now());
    }

    /**
     * 格式化指定日期为操作系统文件路径格式
     */
    public static String formatSaveDate(LocalDate date) {
        String formatted = formatUrlDate(date);
        String[] dateSplits = formatted.split("/");
        return dateSplits[0] + File.separator + dateSplits[1] + File.separator + dateSplits[2];
    }
}
