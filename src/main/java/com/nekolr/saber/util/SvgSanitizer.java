package com.nekolr.saber.util;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SVG 安全消毒工具：防御 XXE、Billion Laughs、文档级处理指令注入以及存储型 XSS（脚本、事件处理器、CSS 绕过与外部引用）
 */
public final class SvgSanitizer {

    private static final int MAX_NODE_COUNT = 50_000;
    private static final String SVG_NAMESPACE = "http://www.w3.org/2000/svg";

    private static final Set<String> ALLOWED_ELEMENTS = Set.of(
            "svg", "g", "defs", "symbol", "title", "desc", "metadata", "switch", "view",
            "path", "circle", "ellipse", "rect", "line", "polyline", "polygon",
            "text", "tspan", "textpath",
            "lineargradient", "radialgradient", "stop", "pattern", "clippath", "mask", "marker", "solidcolor",
            "use", "image", "style",
            "filter", "feblend", "fecolormatrix", "fecomponenttransfer", "fecomposite",
            "feconvolvematrix", "fediffuselighting", "fedisplacementmap", "fedistantlight",
            "fedropshadow", "feflood", "fefunca", "fefuncb", "fefuncg", "fefuncr",
            "fegaussianblur", "femerge", "femergenode", "femorphology", "feoffset",
            "fepointlight", "fespecularlighting", "fespotlight", "fetile", "feturbulence"
    );

    private static final Pattern SAFE_FRAGMENT_REF = Pattern.compile("^#[A-Za-z_][A-Za-z0-9_.:-]*$");
    private static final Pattern SAFE_DATA_IMAGE_URI = Pattern.compile(
            "^data:image/(png|jpeg|jpg|gif|webp);base64,[A-Za-z0-9+/=\\s]+$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern CSS_COMMENT_PATTERN = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern URL_FUNC_PATTERN = Pattern.compile("url\\s*\\(([^)]*)\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DANGEROUS_CSS_PATTERN = Pattern.compile(
            "(@import|expression\\s*\\(|javascript\\s*:|vbscript\\s*:|behavior\\s*:|-moz-binding|data\\s*:)",
            Pattern.CASE_INSENSITIVE
    );

    private SvgSanitizer() {
    }

    /**
     * 解析并消毒 SVG 字节数组，返回安全的 UTF-8 SVG 内容。
     * 若不是合法 SVG 或包含 DOCTYPE/XXE 等非法结构，抛出 {@link IllegalArgumentException}。
     */
    public static byte[] sanitize(byte[] rawSvgBytes) {
        if (rawSvgBytes == null || rawSvgBytes.length == 0) {
            throw new IllegalArgumentException("Empty SVG content");
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);

            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            Document document = builder.parse(new ByteArrayInputStream(rawSvgBytes));

            Element root = document.getDocumentElement();
            if (root == null) {
                throw new IllegalArgumentException("Missing SVG root element");
            }
            String rootName = localNameLower(root);
            String rootNs = root.getNamespaceURI();
            if (!"svg".equals(rootName) || (rootNs != null && !rootNs.isEmpty() && !SVG_NAMESPACE.equals(rootNs))) {
                throw new IllegalArgumentException("Invalid SVG root element");
            }

            // 移除文档级非根元素节点（防御 <?xml-stylesheet ...?> 等处理指令与注释）
            sanitizeDocumentLevel(document, root);

            int[] nodeCounter = new int[]{0};
            sanitizeElement(root, nodeCounter);

            TransformerFactory transformerFactory = TransformerFactory.newInstance();
            transformerFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");

            Transformer transformer = transformerFactory.newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, StandardCharsets.UTF_8.name());
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            transformer.transform(new DOMSource(document), new StreamResult(output));
            return output.toByteArray();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid or unsafe SVG file", e);
        }
    }

    private static void sanitizeDocumentLevel(Document document, Element root) {
        NodeList docChildren = document.getChildNodes();
        List<Node> toRemove = new ArrayList<>();
        for (int i = 0; i < docChildren.getLength(); i++) {
            Node child = docChildren.item(i);
            if (child != root) {
                toRemove.add(child);
            }
        }
        for (Node node : toRemove) {
            document.removeChild(node);
        }
    }

    private static void sanitizeElement(Element element, int[] nodeCounter) {
        if (++nodeCounter[0] > MAX_NODE_COUNT) {
            throw new IllegalArgumentException("SVG exceeds maximum node count");
        }

        String tagName = localNameLower(element);
        sanitizeAttributes(element, tagName);

        if ("style".equals(tagName)) {
            // 始终用纯文本节点覆盖，彻底消除 <style><script>...</script></style> 等嵌套子元素绕过
            String css = element.getTextContent();
            element.setTextContent(isSafeCss(css) ? stripCssComments(css) : "");
            return;
        }

        NodeList children = element.getChildNodes();
        List<Node> toRemove = new ArrayList<>();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            short type = child.getNodeType();
            if (type == Node.ELEMENT_NODE) {
                Element childEl = (Element) child;
                String childName = localNameLower(childEl);
                String childNs = childEl.getNamespaceURI();
                boolean allowedNs = childNs == null || childNs.isEmpty() || SVG_NAMESPACE.equals(childNs);
                if (!allowedNs || !ALLOWED_ELEMENTS.contains(childName)) {
                    toRemove.add(child);
                } else {
                    sanitizeElement(childEl, nodeCounter);
                }
            } else if (type == Node.PROCESSING_INSTRUCTION_NODE || type == Node.COMMENT_NODE) {
                toRemove.add(child);
            }
        }
        for (Node node : toRemove) {
            element.removeChild(node);
        }
    }

    private static void sanitizeAttributes(Element element, String tagName) {
        NamedNodeMap attrs = element.getAttributes();
        List<String> attrNamesToRemove = new ArrayList<>();
        for (int i = 0; i < attrs.getLength(); i++) {
            Node attr = attrs.item(i);
            String fullName = attr.getNodeName();
            String localName = localNameLower(attr);
            String value = attr.getNodeValue();

            // 允许常规 XML 命名空间声明
            if ("xmlns".equalsIgnoreCase(fullName) || fullName.toLowerCase(Locale.ROOT).startsWith("xmlns:")) {
                continue;
            }
            // 移除所有 on* 事件处理器
            if (localName.startsWith("on")) {
                attrNamesToRemove.add(fullName);
                continue;
            }
            if (value == null) {
                continue;
            }
            String trimmed = value.trim();
            if ("href".equals(localName) || "src".equals(localName) || "action".equals(localName) || "formaction".equals(localName)) {
                if (!isSafeHref(tagName, trimmed)) {
                    attrNamesToRemove.add(fullName);
                }
                continue;
            }
            if ("style".equals(localName)) {
                if (!isSafeCss(trimmed)) {
                    attrNamesToRemove.add(fullName);
                }
                continue;
            }
            // 禁止任意属性中的危险协议、反斜杠绕过或外部 url(...) 引用
            if (containsDangerousProtocol(trimmed) || !hasOnlySafeUrlRefs(trimmed)) {
                attrNamesToRemove.add(fullName);
            }
        }
        for (String name : attrNamesToRemove) {
            element.removeAttribute(name);
        }
    }

    private static boolean isSafeHref(String tagName, String value) {
        if (value.isEmpty()) {
            return false;
        }
        if ("image".equals(tagName)) {
            return SAFE_DATA_IMAGE_URI.matcher(value).matches();
        }
        return SAFE_FRAGMENT_REF.matcher(value).matches();
    }

    private static boolean isSafeCss(String css) {
        if (css == null || css.isEmpty()) {
            return true;
        }
        // 拒绝反斜杠转义（防御 \40 import、\75 rl(...) 等 CSS 十六进制转义绕过）
        if (css.indexOf('\\') >= 0) {
            return false;
        }
        // 先剥离注释，避免 u/**/rl(...)、@im/**/port 等注释切分绕过
        String stripped = stripCssComments(css);
        // 拒绝未闭合注释残留
        if (stripped.contains("/*") || stripped.contains("*/")) {
            return false;
        }
        if (DANGEROUS_CSS_PATTERN.matcher(stripped).find()) {
            return false;
        }
        return hasOnlySafeUrlRefs(stripped);
    }

    private static String stripCssComments(String css) {
        return CSS_COMMENT_PATTERN.matcher(css).replaceAll("");
    }

    private static boolean containsDangerousProtocol(String value) {
        String normalized = value.replaceAll("[\\s\\u0000-\\u001F]+", "").toLowerCase(Locale.ROOT);
        return normalized.contains("javascript:")
                || normalized.contains("vbscript:")
                || normalized.contains("data:text/html")
                || normalized.contains("data:image/svg");
    }

    private static boolean hasOnlySafeUrlRefs(String value) {
        Matcher matcher = URL_FUNC_PATTERN.matcher(value);
        while (matcher.find()) {
            String inner = matcher.group(1).trim();
            if ((inner.startsWith("\"") && inner.endsWith("\""))
                    || (inner.startsWith("'") && inner.endsWith("'"))) {
                inner = inner.substring(1, inner.length() - 1).trim();
            }
            if (!SAFE_FRAGMENT_REF.matcher(inner).matches()) {
                return false;
            }
        }
        return true;
    }

    private static String localNameLower(Node node) {
        String local = node.getLocalName();
        if (local == null) {
            String name = node.getNodeName();
            int colon = name.indexOf(':');
            local = colon >= 0 ? name.substring(colon + 1) : name;
        }
        return local.toLowerCase(Locale.ROOT);
    }
}
