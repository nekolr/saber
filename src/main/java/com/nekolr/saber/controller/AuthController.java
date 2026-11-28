package com.nekolr.saber.controller;

import com.nekolr.saber.dao.UserRepository;
import com.nekolr.saber.exception.BadRequestException;
import com.nekolr.saber.security.LoginRequest;
import com.nekolr.saber.security.LoginVo;
import com.nekolr.saber.service.UserService;
import com.nekolr.saber.service.dto.UserDTO;
import com.nekolr.saber.support.ContextHolder;
import com.nekolr.saber.support.I18nUtils;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static com.nekolr.saber.security.LoginRequest.Login;
import static com.nekolr.saber.security.LoginRequest.Register;

/**
 * 身份凭证控制器
 */
@RestController
@RequestMapping("auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final UserRepository userRepository;
    private final ContextHolder contextHolder;
    private final I18nUtils i18nUtils;

    private final Object firstRegisterLock = new Object();

    @Value("${saber.auth.allow-register:false}")
    private boolean allowRegister;

    /**
     * 用户登录
     */
    @PostMapping("/login")
    public ResponseEntity<@NonNull LoginVo> login(@Validated({Login.class}) @RequestBody LoginRequest loginRequest) {
        return ResponseEntity.ok(userService.login(loginRequest));
    }

    /**
     * 用户注册（首次匿名引导注册加互斥锁防止并发 TOCTOU 竞态，且在锁内完成事务提交）
     */
    @PostMapping("/register")
    public ResponseEntity<@NonNull UserDTO> register(@Validated({Register.class, Login.class}) @RequestBody LoginRequest loginRequest) {
        if (!allowRegister && contextHolder.getCurrentUser() == null) {
            synchronized (firstRegisterLock) {
                if (userRepository.count() > 0) {
                    throw new BadRequestException(
                            i18nUtils.getMessage("exception.auth.unauthorized"), HttpStatus.UNAUTHORIZED);
                }
                return ResponseEntity.ok(userService.createUser(loginRequest));
            }
        }
        return ResponseEntity.ok(userService.createUser(loginRequest));
    }

    /**
     * 获取当前用户信息
     */
    @GetMapping("/info")
    public ResponseEntity<@NonNull UserDTO> currentUserInfo() {
        return ResponseEntity.ok(contextHolder.getRequiredCurrentUser());
    }
}
