package com.nekolr.saber;

import com.nekolr.saber.dao.ImageRepository;
import com.nekolr.saber.dao.UserRepository;
import com.nekolr.saber.entity.User;
import com.nekolr.saber.security.jwt.JwtAuthenticationFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.cache.CacheManager;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
class SaberSecurityIntegrationTest {

    @TempDir
    static Path tempImgDir;

    @DynamicPropertySource
    static void registerStorageProperties(DynamicPropertyRegistry registry) {
        registry.add("storage.filesystem.imgFolder", () -> tempImgDir.toAbsolutePath().toString());
    }

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private FilterRegistrationBean<CorsFilter> corsFilterRegistration;

    @Autowired
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ImageRepository imageRepository;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private JsonMapper jsonMapper;

    private MockMvc mockMvc;

    private static final byte[] MINIMAL_PNG = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
    };

    private static final byte[] MINIMAL_WEBP = "RIFF\u0024\u0000\u0000\u0000WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1);

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(corsFilterRegistration.getFilter(), jwtAuthenticationFilter)
                .build();
        imageRepository.deleteAll();
        userRepository.deleteAll();
        cacheManager.getCacheNames().forEach(name -> {
            var cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        });
    }

    @Test
    void shouldSupportFirstUserRegistrationThenLockRegisterAndSupportCorsAndI18n() throws Exception {
        // 1. 数据库为空时，允许首个用户匿名注册
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"alice","password":"Password123","email":"alice@example.com"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"));

        // 密码已使用 BCrypt 加密存储
        User savedAlice = userRepository.findByUsername("alice");
        assertThat(savedAlice).isNotNull();
        assertThat(savedAlice.getPassword()).startsWith("$2");

        // 2. 首个用户创建后，未登录再次注册必须被 401 拦截，CORS 返回 Allow-Origin 但不带 Allow-Credentials
        mockMvc.perform(post("/auth/register")
                        .header(HttpHeaders.ORIGIN, "http://frontend.example.com")
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "en-US")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"bob","password":"Password123","email":"bob@example.com"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://frontend.example.com"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Unauthorized"));

        // 3. 模拟英文系统环境的 Docker 容器，Accept-Language: zh 必须返回中文而非英文
        Locale previousDefault = Locale.getDefault();
        try {
            Locale.setDefault(Locale.US);
            mockMvc.perform(post("/auth/login")
                            .header(HttpHeaders.ACCEPT_LANGUAGE, "zh")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"username":"alice","password":"WrongPassword"}
                                    """))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("无效的用户名或密码"));

            mockMvc.perform(post("/auth/login")
                            .header(HttpHeaders.ACCEPT_LANGUAGE, "en-US")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"username":"alice","password":"WrongPassword"}
                                    """))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Invalid username or password"));
        } finally {
            Locale.setDefault(previousDefault);
        }
    }

    @Test
    void shouldIsolateUserImageCacheAndBlockIdorDelete() throws Exception {
        String aliceToken = registerAndLoginFirstUser("alice", "alice@example.com");
        String bobToken = registerUserWithToken(aliceToken, "bob", "bob@example.com");

        // alice 上传一张 PNG（含超长路径前缀文件名，验证自动剥离并截断到 255）
        String longFilename = "../../dir/" + "a".repeat(300) + ".png";
        MockMultipartFile png = new MockMultipartFile("image", longFilename, "image/png", MINIMAL_PNG);
        mockMvc.perform(multipart("/api/upload")
                        .file(png)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk());

        // alice 查询列表（填充缓存）
        MvcResult aliceListResult = mockMvc.perform(get("/api/images")
                        .param("page", "1")
                        .param("size", "10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andReturn();

        JsonNode aliceList = jsonMapper.readTree(aliceListResult.getResponse().getContentAsString());
        long aliceImageId = aliceList.get("content").get(0).get("id").asLong();
        String savedOriginName = aliceList.get("content").get(0).get("originName").asString();
        assertThat(savedOriginName.length()).isLessThanOrEqualTo(255);
        assertThat(savedOriginName).doesNotContain("/");

        // P0 #1 验证：bob 使用完全相同的分页参数查询，绝不能拿到 alice 的缓存数据
        mockMvc.perform(get("/api/images")
                        .param("page", "1")
                        .param("size", "10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));

        // P0 #2 验证：bob 尝试删除 alice 的图片必须被拒绝（404）
        mockMvc.perform(delete("/api/images")
                        .param("id", String.valueOf(aliceImageId))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isNotFound());

        // alice 自己的图片仍然完好
        mockMvc.perform(get("/api/images")
                        .param("page", "1")
                        .param("size", "10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));

        // alice 自己删除成功
        mockMvc.perform(delete("/api/images")
                        .param("id", String.valueOf(aliceImageId))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/images")
                        .param("page", "1")
                        .param("size", "10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
    }

    @Test
    void shouldEnforceUploadAllowlistSupportWebpAndSanitizeSvgWithSandboxCsp() throws Exception {
        String token = registerAndLoginFirstUser("alice", "alice@example.com");

        // 拒绝 HTML 文件
        MockMultipartFile evilHtml = new MockMultipartFile(
                "image", "evil.html", "text/html", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/upload")
                        .file(evilHtml)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest());

        // 拒绝伪装为 .png 的 MZ 可执行文件
        MockMultipartFile disguisedExe = new MockMultipartFile(
                "image", "fake.png", "image/png", new byte[]{0x4D, 0x5A, (byte) 0x90, 0x00, 0x03, 0x00});
        mockMvc.perform(multipart("/api/upload")
                        .file(disguisedExe)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest());

        // 拒绝含 XXE DOCTYPE 的 SVG
        MockMultipartFile xxeSvg = new MockMultipartFile(
                "image", "xxe.svg", "image/svg+xml",
                "<?xml version=\"1.0\"?><!DOCTYPE svg [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><svg xmlns=\"http://www.w3.org/2000/svg\"/>"
                        .getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/upload")
                        .file(xxeSvg)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest());

        // 正常支持 WebP
        MockMultipartFile webp = new MockMultipartFile("image", "pic.webp", "image/webp", MINIMAL_WEBP);
        MvcResult webpResult = mockMvc.perform(multipart("/api/upload")
                        .file(webp)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(webpResult.getResponse().getContentAsString()).endsWith(".webp");

        // 保留支持 SVG，同时消毒嵌套 <style><script> 等 XSS 并在访问 /images/** 时下发 sandbox CSP + nosniff
        String dirtySvg = "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"><style><script>alert(3)</script></style><script>alert(2)</script><rect width=\"10\" height=\"10\"/></svg>";
        MockMultipartFile svgFile = new MockMultipartFile(
                "image", "icon.svg", "image/svg+xml", dirtySvg.getBytes(StandardCharsets.UTF_8));
        MvcResult svgUploadResult = mockMvc.perform(multipart("/api/upload")
                        .file(svgFile)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        String shortName = svgUploadResult.getResponse().getContentAsString();
        assertThat(shortName).endsWith(".svg");

        mockMvc.perform(get("/images/" + shortName))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", containsString("sandbox")))
                .andExpect(content().string(containsString("<rect")))
                .andExpect(content().string(not(containsString("<script"))))
                .andExpect(content().string(not(containsString("onload"))));
    }

    @Test
    void shouldHandleClientErrorsPathTraversalAndPasswordByteLimitsProperly() throws Exception {
        String token = registerAndLoginFirstUser("alice", "alice@example.com");

        // 重复用户名返回 409 Conflict
        mockMvc.perform(post("/auth/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"alice","password":"Password123","email":"other@example.com"}
                                """))
                .andExpect(status().isConflict());

        // 25 个中文字符（75 UTF-8 字节 > BCrypt 72 字节上限）返回 400 而非 500
        String longUtf8Password = "密".repeat(25);
        mockMvc.perform(post("/auth/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"charlie","password":"%s","email":"charlie@example.com"}
                                """.formatted(longUtf8Password)))
                .andExpect(status().isBadRequest());

        // 拦截含 ; 与 .. 的可疑路径绕过尝试
        mockMvc.perform(get("/images/..;/api/images"))
                .andExpect(status().isBadRequest());

        // 空文件上传返回 400
        MockMultipartFile emptyFile = new MockMultipartFile("image", "empty.png", "image/png", new byte[0]);
        mockMvc.perform(multipart("/api/upload")
                        .file(emptyFile)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest());

        // 404 不再吞成 500
        mockMvc.perform(get("/images/not-found.png"))
                .andExpect(status().isNotFound());

        // 405 不再吞成 500
        mockMvc.perform(put("/auth/info")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isMethodNotAllowed());

        // page=abc 返回国际化通用参数错误，不透传 Spring 内部异常文本
        mockMvc.perform(get("/api/images")
                        .param("page", "abc")
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "zh-CN")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求参数无效"));

        // 分页 size 超上限自动钳制为 100
        mockMvc.perform(get("/api/images")
                        .param("page", "1")
                        .param("size", "2147483647")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(100));
    }

    private String registerAndLoginFirstUser(String username, String email) throws Exception {
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"Password123","email":"%s"}
                                """.formatted(username, email)))
                .andExpect(status().isOk());
        return login(username, "Password123");
    }

    private String registerUserWithToken(String creatorToken, String username, String email) throws Exception {
        mockMvc.perform(post("/auth/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"Password123","email":"%s"}
                                """.formatted(username, email)))
                .andExpect(status().isOk());
        return login(username, "Password123");
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(result.getResponse().getContentAsString()).get("token").asString();
    }
}
