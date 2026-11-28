package com.nekolr.saber.exception.handler;

import com.nekolr.saber.exception.BadRequestException;
import com.nekolr.saber.exception.ErrorResponse;
import com.nekolr.saber.support.I18nUtils;
import com.nekolr.saber.util.ThrowableUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

import static org.springframework.http.HttpStatus.*;

@RestControllerAdvice
@Slf4j
@RequiredArgsConstructor
public class GlobalExceptionHandler {

    private final I18nUtils i18nUtils;

    /**
     * 处理所有未知异常
     */
    @ExceptionHandler(value = Exception.class)
    public ResponseEntity<@NonNull ErrorResponse> handleException(Exception e) {
        log.error(ThrowableUtils.getStackTrace(e));
        String message = i18nUtils.getMessage("exception.internal.server_error");
        return this.buildResponseEntity(new ErrorResponse(INTERNAL_SERVER_ERROR.value(), message));
    }

    /**
     * 处理业务/无效请求异常
     */
    @ExceptionHandler(value = BadRequestException.class)
    public ResponseEntity<@NonNull ErrorResponse> handleBadRequestException(BadRequestException e) {
        log.warn("Request rejected [{}]: {}", e.getStatus(), e.getMessage());
        return this.buildResponseEntity(new ErrorResponse(e.getStatus(), e.getMessage()));
    }

    /**
     * 处理请求体参数校验异常
     */
    @ExceptionHandler(value = MethodArgumentNotValidException.class)
    public ResponseEntity<@NonNull ErrorResponse> handleMethodArgumentNotValidException(MethodArgumentNotValidException e) {
        log.debug("Validation failed: {}", e.getMessage());
        List<ObjectError> errorList = e.getBindingResult().getAllErrors();
        return this.buildResponseEntity(new ErrorResponse(BAD_REQUEST.value(), this.buildErrorMessage(errorList)));
    }

    /**
     * 处理表单/查询参数绑定异常（例如 page=abc）
     */
    @ExceptionHandler(value = BindException.class)
    public ResponseEntity<@NonNull ErrorResponse> handleBindException(BindException e) {
        log.debug("Parameter binding failed: {}", e.getMessage());
        List<ObjectError> errorList = e.getBindingResult().getAllErrors();
        return this.buildResponseEntity(new ErrorResponse(BAD_REQUEST.value(), this.buildErrorMessage(errorList)));
    }

    /**
     * 处理缺少必要参数、参数类型不匹配或请求体不可读异常
     */
    @ExceptionHandler(value = {
            MissingServletRequestParameterException.class,
            MissingServletRequestPartException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class
    })
    public ResponseEntity<@NonNull ErrorResponse> handleClientBadRequest(Exception e) {
        log.debug("Bad request: {}", e.getMessage());
        String message = i18nUtils.getMessage("exception.request.bad_request");
        return this.buildResponseEntity(new ErrorResponse(BAD_REQUEST.value(), message));
    }

    /**
     * 处理静态资源或接口 404 异常
     */
    @ExceptionHandler(value = NoResourceFoundException.class)
    public ResponseEntity<@NonNull ErrorResponse> handleNoResourceFound(NoResourceFoundException e) {
        log.debug("Resource not found: {}", e.getResourcePath());
        String message = i18nUtils.getMessage("exception.request.not_found");
        return this.buildResponseEntity(new ErrorResponse(NOT_FOUND.value(), message));
    }

    /**
     * 处理不支持的 HTTP 方法异常
     */
    @ExceptionHandler(value = HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<@NonNull ErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.debug("Method not supported: {}", e.getMethod());
        String message = i18nUtils.getMessage("exception.request.method_not_allowed");
        return this.buildResponseEntity(new ErrorResponse(METHOD_NOT_ALLOWED.value(), message));
    }

    /**
     * 处理上传文件超大异常
     */
    @ExceptionHandler(value = MaxUploadSizeExceededException.class)
    public ResponseEntity<@NonNull ErrorResponse> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException e) {
        log.warn("Upload size exceeded: {}", e.getMessage());
        String message = i18nUtils.getMessage("exception.file.too_large");
        return this.buildResponseEntity(new ErrorResponse(CONTENT_TOO_LARGE.value(), message));
    }

    /**
     * 处理并发写入唯一约束冲突
     */
    @ExceptionHandler(value = DataIntegrityViolationException.class)
    public ResponseEntity<@NonNull ErrorResponse> handleDataIntegrityViolation(DataIntegrityViolationException e) {
        log.warn("Data integrity violation: {}", e.getMostSpecificCause().getMessage());
        String message = i18nUtils.getMessage("exception.request.bad_request");
        return this.buildResponseEntity(new ErrorResponse(CONFLICT.value(), message));
    }

    /**
     * 构建错误消息
     */
    private String buildErrorMessage(List<ObjectError> errorList) {
        StringBuilder stringBuilder = new StringBuilder();
        String separator = i18nUtils.getMessage("message.separator");
        for (ObjectError error : errorList) {
            String message;
            if (error instanceof FieldError fieldError && fieldError.isBindingFailure()) {
                message = i18nUtils.getMessage("exception.request.bad_request");
            } else {
                String rawMessage = error.getDefaultMessage();
                message = StringUtils.hasText(rawMessage)
                        ? i18nUtils.getMessage(rawMessage)
                        : i18nUtils.getMessage("exception.request.bad_request");
            }
            if (StringUtils.hasText(message)) {
                if (!stringBuilder.isEmpty()) {
                    stringBuilder.append(separator).append(" ");
                }
                stringBuilder.append(message);
            }
        }
        if (stringBuilder.isEmpty()) {
            return i18nUtils.getMessage("exception.request.bad_request");
        }
        return stringBuilder.toString();
    }

    /**
     * 创建响应实体
     */
    private ResponseEntity<@NonNull ErrorResponse> buildResponseEntity(ErrorResponse errorResponse) {
        return new ResponseEntity<>(errorResponse, HttpStatus.valueOf(errorResponse.getStatus()));
    }
}
