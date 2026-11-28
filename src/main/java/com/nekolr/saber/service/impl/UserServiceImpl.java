package com.nekolr.saber.service.impl;

import com.nekolr.saber.dao.UserRepository;
import com.nekolr.saber.entity.User;
import com.nekolr.saber.exception.BadRequestException;
import com.nekolr.saber.security.LoginRequest;
import com.nekolr.saber.security.LoginVo;
import com.nekolr.saber.security.jwt.TokenProvider;
import com.nekolr.saber.service.UserQueryService;
import com.nekolr.saber.service.UserService;
import com.nekolr.saber.service.dto.UserDTO;
import com.nekolr.saber.service.mapper.UserMapper;
import com.nekolr.saber.support.I18nUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "user")
public class UserServiceImpl implements UserService {

    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_BCRYPT_PASSWORD_BYTES = 72;

    private final I18nUtils i18nUtils;
    private final UserMapper userMapper;
    private final TokenProvider tokenProvider;
    private final PasswordEncoder passwordEncoder;
    private final UserRepository userRepository;
    private final UserQueryService userQueryService;

    @Override
    @CacheEvict(allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public UserDTO createUser(LoginRequest authUser) {
        validatePasswordBounds(authUser.getPassword());

        // 同时校验跨列重名（避免某用户 username 与另一用户 email 相同导致登录查询返回多条记录）
        if (Objects.nonNull(userRepository.findByUsernameOrEmail(authUser.getUsername(), authUser.getUsername()))) {
            throw new BadRequestException(
                    i18nUtils.getMessage("exception.user.username_exists"), HttpStatus.CONFLICT);
        }

        if (Objects.nonNull(userRepository.findByUsernameOrEmail(authUser.getEmail(), authUser.getEmail()))) {
            throw new BadRequestException(
                    i18nUtils.getMessage("exception.user.email_exists"), HttpStatus.CONFLICT);
        }

        User user = new User();
        user.setUsername(authUser.getUsername());
        user.setEmail(authUser.getEmail());
        user.setPassword(passwordEncoder.encode(authUser.getPassword()));

        try {
            return userMapper.toDto(userRepository.saveAndFlush(user));
        } catch (DataIntegrityViolationException e) {
            if (Objects.nonNull(userRepository.findByEmail(authUser.getEmail()))) {
                throw new BadRequestException(
                        i18nUtils.getMessage("exception.user.email_exists"), HttpStatus.CONFLICT);
            }
            throw new BadRequestException(
                    i18nUtils.getMessage("exception.user.username_exists"), HttpStatus.CONFLICT);
        }
    }

    @Override
    public LoginVo login(LoginRequest loginRequest) {
        UserDTO user = userQueryService.findByUsernameOrEmail(loginRequest.getUsername());

        if (Objects.isNull(user) || !passwordEncoder.matches(loginRequest.getPassword(), user.getPassword())) {
            throw new BadRequestException(i18nUtils.getMessage("exception.user.invalid_credentials"));
        }

        String token = tokenProvider.createToken(user.getUsername());
        return new LoginVo(token, user);
    }

    private void validatePasswordBounds(String rawPassword) {
        if (rawPassword == null
                || rawPassword.length() < MIN_PASSWORD_LENGTH
                || rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_PASSWORD_BYTES) {
            throw new BadRequestException(i18nUtils.getMessage("exception.user.password_length"));
        }
    }
}
