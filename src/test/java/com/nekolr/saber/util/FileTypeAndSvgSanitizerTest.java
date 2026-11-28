package com.nekolr.saber.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileTypeAndSvgSanitizerTest {

    @Test
    void shouldDetectSupportedImageTypesAndRejectNonImages() {
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00};
        byte[] jpg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        byte[] gif = "GIF89a...".getBytes(StandardCharsets.US_ASCII);
        byte[] webp = "RIFF\u0024\u0000\u0000\u0000WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1);
        byte[] validBmp = new byte[]{
                'B', 'M', 0x36, 0x00, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00,
                0x36, 0x00, 0x00, 0x00
        };
        byte[] plainTextBm = "BM hello world plain text".getBytes(StandardCharsets.UTF_8);
        byte[] mif1Avif = new byte[]{
                0x00, 0x00, 0x00, 0x18,
                'f', 't', 'y', 'p',
                'm', 'i', 'f', '1',
                0x00, 0x00, 0x00, 0x00,
                'm', 'i', 'f', '1',
                'a', 'v', 'i', 'f'
        };
        byte[] bareSvg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><circle r=\"5\"/></svg>".getBytes(StandardCharsets.UTF_8);
        byte[] xmlSvg = "<?xml version=\"1.0\"?><!-- note --><svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8);
        byte[] longCommentSvg = ("<!-- " + "a".repeat(800) + " --><svg xmlns=\"http://www.w3.org/2000/svg\"/>")
                .getBytes(StandardCharsets.UTF_8);

        byte[] xmlStylesheetSvg = "<?xml-stylesheet type=\"text/xsl\" href=\"evil.xsl\"?><svg xmlns=\"http://www.w3.org/2000/svg\"/>"
                .getBytes(StandardCharsets.UTF_8);
        byte[] html = "<html><body><script>alert(1)</script></body></html>".getBytes(StandardCharsets.UTF_8);
        byte[] exe = new byte[]{0x4D, 0x5A, (byte) 0x90, 0x00, 0x03, 0x00};
        byte[] zip = new byte[]{0x50, 0x4B, 0x03, 0x04, 0x14, 0x00};

        assertThat(FileTypeUtil.detectImageType(png)).isEqualTo("png");
        assertThat(FileTypeUtil.detectImageType(jpg)).isEqualTo("jpg");
        assertThat(FileTypeUtil.detectImageType(gif)).isEqualTo("gif");
        assertThat(FileTypeUtil.detectImageType(webp)).isEqualTo("webp");
        assertThat(FileTypeUtil.detectImageType(validBmp)).isEqualTo("bmp");
        assertThat(FileTypeUtil.detectImageType(mif1Avif)).isEqualTo("avif");
        assertThat(FileTypeUtil.detectImageType(bareSvg)).isEqualTo("svg");
        assertThat(FileTypeUtil.detectImageType(xmlSvg)).isEqualTo("svg");
        assertThat(FileTypeUtil.detectImageType(longCommentSvg)).isEqualTo("svg");

        assertThat(FileTypeUtil.detectImageType(plainTextBm)).isNull();
        assertThat(FileTypeUtil.detectImageType(xmlStylesheetSvg)).isNull();
        assertThat(FileTypeUtil.detectImageType(html)).isNull();
        assertThat(FileTypeUtil.detectImageType(exe)).isNull();
        assertThat(FileTypeUtil.detectImageType(zip)).isNull();
    }

    @Test
    void shouldSanitizeXssAndCssAndPiBypassesFromSvgWhilePreservingSafeGraphics() {
        String maliciousSvg = """
                <?xml version="1.0"?>
                <?xml-stylesheet type="text/xsl" href="https://evil.example/a.xsl"?>
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" onload="alert(1)">
                  <defs>
                    <linearGradient id="g1"><stop offset="0%" stop-color="#fff"/></linearGradient>
                  </defs>
                  <style><script>alert('nested-style-xss')</script></style>
                  <style>.a { background: u/**/rl(https://evil.example/bg.png); }</style>
                  <style>\\40 import "https://evil.example/x.css";</style>
                  <style>.ok { fill: red; }</style>
                  <script>alert('xss')</script>
                  <foreignObject><body xmlns="http://www.w3.org/1999/xhtml"><img src="x" onerror="alert(2)"/></body></foreignObject>
                  <rect width="100" height="100" fill="url(#g1)" style="background: \\75 rl(https://evil.example/a)" onclick="alert(3)"/>
                  <use href="#g1"/>
                  <use xlink:href="javascript:alert(4)"/>
                  <use href="https://evil.example/a.svg#x"/>
                </svg>
                """;

        byte[] cleaned = SvgSanitizer.sanitize(maliciousSvg.getBytes(StandardCharsets.UTF_8));
        String output = new String(cleaned, StandardCharsets.UTF_8);

        assertThat(output).contains("<rect");
        assertThat(output).contains("url(#g1)");
        assertThat(output).contains("href=\"#g1\"");
        assertThat(output).contains(".ok { fill: red; }");
        assertThat(output).doesNotContain("xml-stylesheet");
        assertThat(output).doesNotContain("<script");
        assertThat(output).doesNotContain("foreignObject");
        assertThat(output).doesNotContain("onload");
        assertThat(output).doesNotContain("onclick");
        assertThat(output).doesNotContain("javascript:");
        assertThat(output).doesNotContain("evil.example");
        assertThat(output).doesNotContain("\\40");
        assertThat(output).doesNotContain("\\75");
    }

    @Test
    void shouldRejectXxeDoctypeAndNonSvgXml() {
        String xxeSvg = """
                <?xml version="1.0"?>
                <!DOCTYPE svg [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
                <svg xmlns="http://www.w3.org/2000/svg"><text>&xxe;</text></svg>
                """;
        String nonSvg = "<root><child/></root>";

        assertThatThrownBy(() -> SvgSanitizer.sanitize(xxeSvg.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SvgSanitizer.sanitize(nonSvg.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
