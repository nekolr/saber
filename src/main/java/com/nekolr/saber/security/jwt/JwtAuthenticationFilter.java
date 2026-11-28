package com.nekolr.saber.security.jwt;

import com.nekolr.saber.dao.UserRepository;
import com.nekolr.saber.exception.ErrorResponse;
import com.nekolr.saber.service.UserQueryService;
import com.nekolr.saber.service.dto.UserDTO;
import com.nekolr.saber.support.ContextHolder;
import com.nekolr.saber.support.I18nUtils;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.LocaleResolver;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;

@Slf4j
@Component
@NullMarked
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String[] READ_ONLY_WHITE_LIST_PATTERNS = {
            "/",
            "/images/**",
            "/assets/**",
            "/index.html",
            "/favicon.ico",
            "/favicon.png"
    };

    private static final String LOGIN_PATH = "/auth/login";
    private static final String REGISTER_PATH = "/auth/register";
    private static final String IMAGE_PATH_PATTERN = "/images/**";

    private final TokenProvider tokenProvider;
    private final ContextHolder contextHolder;
    private final UserQueryService userQueryService;
    private final UserRepository userRepository;
    private final I18nUtils i18nUtils;
    private final LocaleResolver localeResolver;
    private final JsonMapper jsonMapper;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    @Value("${saber.auth.allow-register:false}")
    private boolean allowRegister;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws IOException, ServletException {
        String rawUri = request.getRequestURI();
        if (isSuspiciousPath(rawUri)) {
            applySecurityHeaders(response, "/");
            sendErrorResponse(request, response, HttpServletResponse.SC_BAD_REQUEST, "exception.request.bad_request");
            return;
        }

        String path = resolveApplicationPath(request, rawUri);
        applySecurityHeaders(response, path);

        // 检查是否为不需要认证的路径
        if (isAnonymous(path, request.getMethod())) {
            chain.doFilter(request, response);
            return;
        }

        String jwt = this.resolveToken(request);
        Claims claims;
        if (StringUtils.hasText(jwt) && (claims = tokenProvider.getClaims(jwt)) != null) {
            String username = claims.getSubject();
            UserDTO userDTO = contextHolder.getCurrentUser();
            if (Objects.isNull(userDTO)) {
                // 只判断 token 合法有效，真正的用户信息通过查询数据库得到
                UserDTO user = userQueryService.findByUsernameOrEmail(username);
                if (Objects.nonNull(user)) {
                    // 使用 ScopedValue 在整个过滤器链执行期间绑定用户信息，并原生透传 Servlet/IO 异常
                    try {
                        contextHolder.callWithUser(user, () -> {
                            log.debug("set Authentication to scoped context for '{}', uri: {}", username, path);
                            chain.doFilter(request, response);
                            return null;
                        });
                    } catch (IOException | ServletException | RuntimeException e) {
                        throw e;
                    } catch (Throwable t) {
                        throw new ServletException(t);
                    }
                } else {
                    sendErrorResponse(request, response, HttpServletResponse.SC_UNAUTHORIZED, "exception.auth.unauthorized");
                }
            } else {
                chain.doFilter(request, response);
            }
        } else {
            log.debug("no valid JWT token found, uri: {}", path);
            sendErrorResponse(request, response, HttpServletResponse.SC_UNAUTHORIZED, "exception.auth.unauthorized");
        }
    }

    private void applySecurityHeaders(HttpServletResponse response, String path) {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "SAMEORIGIN");
        response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
        // 图片资源路径施加严格沙箱 CSP，为保留的 SVG 支持提供纵深防御
        if (pathMatcher.match(IMAGE_PATH_PATTERN, path)) {
            response.setHeader(
                    "Content-Security-Policy",
                    "default-src 'none'; style-src 'unsafe-inline'; img-src 'self' data:; sandbox"
            );
        }
    }

    private boolean isSuspiciousPath(String rawUri) {
        if (!StringUtils.hasLength(rawUri)) {
            return false;
        }
        String lower = rawUri.toLowerCase(Locale.ROOT);
        return lower.contains(";")
                || lower.contains("..")
                || lower.contains("\\")
                || lower.contains("%2e")
                || lower.contains("%2f")
                || lower.contains("%5c")
                || lower.contains("%3b");
    }

    private String resolveApplicationPath(HttpServletRequest request, String rawUri) {
        String path = rawUri;
        String contextPath = request.getContextPath();
        if (StringUtils.hasLength(contextPath) && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }
        // 规范化多余的连续斜杠
        path = path.replaceAll("/{2,}", "/");
        return StringUtils.hasLength(path) ? path : "/";
    }

    private boolean isAnonymous(String path, String method) {
        // OPTIONS 预检请求可以匿名访问
        if (HttpMethod.OPTIONS.matches(method)) {
            return true;
        }

        // 登录请求不拦截（仅允许 POST 方法）
        if (pathMatcher.match(LOGIN_PATH, path) && HttpMethod.POST.matches(method)) {
            return true;
        }

        // 注册请求：显式开启公开注册，或系统尚无任何账号时允许首次引导注册（最终竞态由业务层互斥保护）
        if (pathMatcher.match(REGISTER_PATH, path) && HttpMethod.POST.matches(method)) {
            return allowRegister || userRepository.count() == 0;
        }

        // 静态资源与图片仅对 GET/HEAD 匿名放行
        if (HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method)) {
            for (String pattern : READ_ONLY_WHITE_LIST_PATTERNS) {
                if (pathMatcher.match(pattern, path)) {
                    return true;
                }
            }
        }

        return false;
    }

    private void sendErrorResponse(HttpServletRequest request, HttpServletResponse response, int status, String messageKey) throws IOException {
        LocaleContextHolder.setLocale(localeResolver.resolveLocale(request));
        try {
            response.setStatus(status);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            ErrorResponse errorResponse = new ErrorResponse(status, i18nUtils.getMessage(messageKey));
            response.getWriter().write(jsonMapper.writeValueAsString(errorResponse));
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    private @Nullable String resolveToken(HttpServletRequest request) {
        String bearerToken = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            String token = bearerToken.substring(7).trim();
            return StringUtils.hasText(token) ? token : null;
        }
        return null;
    }
}
