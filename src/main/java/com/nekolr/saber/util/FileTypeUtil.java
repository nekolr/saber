package com.nekolr.saber.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 基于文件魔数的图片类型检测工具（仅识别允许的图片格式）
 */
public final class FileTypeUtil {

    public static final int HEADER_READ_LIMIT = 4096;

    private FileTypeUtil() {
    }

    /**
     * 从输入流头部识别允许的图片扩展名，未识别或非图片返回 null。
     * 调用方需确保流支持 mark/reset 并在调用前后自行管理。
     */
    public static String getImageType(InputStream in) throws IOException {
        byte[] header = in.readNBytes(HEADER_READ_LIMIT);
        if (header.length == 0) {
            return null;
        }
        return detectImageType(header);
    }

    public static String detectImageType(byte[] header) {
        if (header == null || header.length < 3) {
            return null;
        }
        // JPEG: FF D8 FF
        if ((header[0] & 0xFF) == 0xFF
                && (header[1] & 0xFF) == 0xD8
                && (header[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (header.length >= 8
                && (header[0] & 0xFF) == 0x89
                && header[1] == 0x50
                && header[2] == 0x4E
                && header[3] == 0x47
                && header[4] == 0x0D
                && header[5] == 0x0A
                && header[6] == 0x1A
                && header[7] == 0x0A) {
            return "png";
        }
        // GIF: GIF87a / GIF89a
        if (header.length >= 6
                && header[0] == 'G' && header[1] == 'I' && header[2] == 'F'
                && header[3] == '8'
                && (header[4] == '7' || header[4] == '9')
                && header[5] == 'a') {
            return "gif";
        }
        // WebP: RIFF....WEBP
        if (header.length >= 12
                && header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P') {
            return "webp";
        }
        // BMP: 至少 14 字节文件头，前 2 字节为 BM，保留字段（偏移 6..9）为 0
        if (header.length >= 14
                && header[0] == 'B' && header[1] == 'M'
                && header[6] == 0 && header[7] == 0
                && header[8] == 0 && header[9] == 0) {
            return "bmp";
        }
        // TIFF: II*\0 (little-endian) or MM\0* (big-endian)
        if (header.length >= 4 && (
                (header[0] == 'I' && header[1] == 'I' && (header[2] & 0xFF) == 0x2A && header[3] == 0x00)
                        || (header[0] == 'M' && header[1] == 'M' && header[2] == 0x00 && (header[3] & 0xFF) == 0x2A))) {
            return "tif";
        }
        // ICO: 00 00 01 00
        if (header.length >= 4
                && header[0] == 0x00 && header[1] == 0x00
                && header[2] == 0x01 && header[3] == 0x00) {
            return "ico";
        }
        // ISO BMFF (AVIF / HEIC): ....ftyp<majorBrand><minorVersion><compatibleBrands...>
        if (header.length >= 12
                && header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p') {
            String detected = detectIsoBmffImage(header);
            if (detected != null) {
                return detected;
            }
        }
        // SVG: 跳过可选 BOM、空白、标准 XML 声明与注释后，以 <svg 开头
        if (looksLikeSvg(header)) {
            return "svg";
        }
        return null;
    }

    private static String detectIsoBmffImage(byte[] header) {
        String majorBrand = new String(header, 8, 4, StandardCharsets.US_ASCII);
        if ("avif".equals(majorBrand) || "avis".equals(majorBrand)) {
            return "avif";
        }
        if ("heic".equals(majorBrand) || "heix".equals(majorBrand)) {
            return "heic";
        }
        if ("mif1".equals(majorBrand) || "msf1".equals(majorBrand)) {
            int boxSize = ((header[0] & 0xFF) << 24)
                    | ((header[1] & 0xFF) << 16)
                    | ((header[2] & 0xFF) << 8)
                    | (header[3] & 0xFF);
            int limit = Math.min(header.length, boxSize >= 16 ? boxSize : header.length);
            boolean hasHeic = false;
            for (int offset = 16; offset + 4 <= limit; offset += 4) {
                String brand = new String(header, offset, 4, StandardCharsets.US_ASCII);
                if ("avif".equals(brand) || "avis".equals(brand)) {
                    return "avif";
                }
                if ("heic".equals(brand) || "heix".equals(brand) || "hevc".equals(brand)) {
                    hasHeic = true;
                }
            }
            return hasHeic ? "heic" : null;
        }
        return null;
    }

    private static boolean looksLikeSvg(byte[] header) {
        int offset = 0;
        // 跳过 UTF-8 BOM
        if (header.length >= 3
                && (header[0] & 0xFF) == 0xEF
                && (header[1] & 0xFF) == 0xBB
                && (header[2] & 0xFF) == 0xBF) {
            offset = 3;
        }
        // 包含 NUL 字节说明不是文本 SVG
        for (int i = offset; i < header.length; i++) {
            if (header[i] == 0) {
                return false;
            }
        }
        String text = new String(header, offset, header.length - offset, StandardCharsets.UTF_8).trim();
        String lower = text.toLowerCase(Locale.ROOT);
        int idx = 0;
        while (idx < lower.length()) {
            while (idx < lower.length() && Character.isWhitespace(lower.charAt(idx))) {
                idx++;
            }
            // 仅允许标准 <?xml ...?> 声明（<?xml 后必须紧跟空白），拒绝 <?xml-stylesheet ...?> 等处理指令
            if (lower.startsWith("<?xml", idx)
                    && idx + 5 < lower.length()
                    && Character.isWhitespace(lower.charAt(idx + 5))) {
                int end = lower.indexOf("?>", idx + 6);
                if (end == -1) {
                    return false;
                }
                idx = end + 2;
            } else if (lower.startsWith("<!--", idx)) {
                int end = lower.indexOf("-->", idx + 4);
                if (end == -1) {
                    return false;
                }
                idx = end + 3;
            } else {
                break;
            }
        }
        if (!lower.startsWith("<svg", idx)) {
            return false;
        }
        int nextPos = idx + 4;
        if (nextPos >= lower.length()) {
            return true;
        }
        char nextChar = lower.charAt(nextPos);
        return Character.isWhitespace(nextChar) || nextChar == '>' || nextChar == '/';
    }
}
