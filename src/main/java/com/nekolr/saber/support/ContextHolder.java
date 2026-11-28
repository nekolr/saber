package com.nekolr.saber.support;

import com.nekolr.saber.exception.BadRequestException;
import com.nekolr.saber.service.dto.UserDTO;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ContextHolder {

    private final I18nUtils i18nUtils;

    private static final ScopedValue<UserDTO> USER = ScopedValue.newInstance();

    /**
     * 在指定作用域内执行操作，期间 USER 绑定到指定用户
     */
    public void runWithUser(UserDTO user, Runnable runnable) {
        ScopedValue.where(USER, user).run(runnable);
    }

    /**
     * 在指定作用域内执行操作并返回结果，期间 USER 绑定到指定用户
     */
    public <R, X extends Throwable> R callWithUser(UserDTO user, ScopedValue.CallableOp<? extends R, X> op) throws X {
        return ScopedValue.where(USER, user).call(op);
    }

    /**
     * 获取当前作用域绑定的用户信息，未绑定返回 null
     */
    public @Nullable UserDTO getCurrentUser() {
        return USER.isBound() ? USER.get() : null;
    }

    /**
     * 获取当前已认证用户信息，未认证时抛出 401 异常
     */
    public UserDTO getRequiredCurrentUser() {
        UserDTO user = getCurrentUser();
        if (user == null) {
            String message = i18nUtils.getMessage("exception.auth.unauthorized");
            throw new BadRequestException(message, HttpStatus.UNAUTHORIZED);
        }
        return user;
    }
}
