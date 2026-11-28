package com.nekolr.saber.config;

import com.nekolr.saber.dao.UserRepository;
import com.nekolr.saber.security.LoginRequest;
import com.nekolr.saber.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;

/**
 * 首次部署管理员账号引导器：当数据库中尚无任何用户且通过环境变量配置了初始管理员密码时自动创建。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminBootstrapInitializer implements ApplicationRunner {

    private final UserRepository userRepository;
    private final UserService userService;

    @Value("${saber.auth.init-admin.username:admin}")
    private String initUsername;

    @Value("${saber.auth.init-admin.password:}")
    private String initPassword;

    @Value("${saber.auth.init-admin.email:admin@localhost}")
    private String initEmail;

    @Override
    public void run(ApplicationArguments args) {
        if (userRepository.count() > 0) {
            return;
        }
        if (StringUtils.hasText(initPassword)) {
            int utf8Bytes = initPassword.getBytes(StandardCharsets.UTF_8).length;
            if (initPassword.length() < 8 || utf8Bytes > 72) {
                log.error("SABER_ADMIN_PASSWORD must be at least 8 characters and at most 72 UTF-8 bytes; skipping bootstrap admin creation.");
                return;
            }
            LoginRequest request = new LoginRequest();
            request.setUsername(initUsername);
            request.setPassword(initPassword);
            request.setEmail(initEmail);
            userService.createUser(request);
            log.info("Initialized bootstrap admin user '{}'.", initUsername);
        } else {
            log.warn("No users exist in database. Set SABER_ADMIN_PASSWORD to auto-create an initial account, "
                    + "or register the first account via POST /auth/register.");
        }
    }
}
