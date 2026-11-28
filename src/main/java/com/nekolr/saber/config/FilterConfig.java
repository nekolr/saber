package com.nekolr.saber.config;

import com.nekolr.saber.security.jwt.JwtAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.Arrays;
import java.util.List;

@Configuration
@RequiredArgsConstructor
public class FilterConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    @Value("${cors.allowOrigin:http://localhost:8888}")
    private String allowOrigin;

    /**
     * CORS 过滤器优先于 JWT 认证过滤器执行，确保 401 等鉴权响应同样携带 CORS 头；
     * 使用 allowedOriginPatterns 支持通配符（如 *）及逗号分隔多域名且不会与 allowCredentials 冲突。
     */
    @Bean
    public FilterRegistrationBean<@NonNull CorsFilter> corsFilterRegistration() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> originPatterns = Arrays.stream(allowOrigin.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        config.setAllowedOriginPatterns(originPatterns);
        config.setAllowCredentials(false);
        config.addAllowedMethod(CorsConfiguration.ALL);
        config.addAllowedHeader(CorsConfiguration.ALL);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);

        FilterRegistrationBean<@NonNull CorsFilter> registrationBean = new FilterRegistrationBean<>(new CorsFilter(source));
        registrationBean.addUrlPatterns("/*");
        registrationBean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registrationBean.setName("corsFilter");
        return registrationBean;
    }

    @Bean
    public FilterRegistrationBean<@NonNull JwtAuthenticationFilter> jwtAuthenticationFilterRegistration() {
        FilterRegistrationBean<@NonNull JwtAuthenticationFilter> registrationBean = new FilterRegistrationBean<>();
        registrationBean.setFilter(jwtAuthenticationFilter);
        registrationBean.addUrlPatterns("/*");
        registrationBean.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        registrationBean.setName("jwtAuthenticationFilter");
        return registrationBean;
    }
}
