package com.helix.quant.auth;

import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.util.UUID;

/**
 * 认证与账号相关异常的全局处理，把领域异常映射为对应 HTTP 状态与标准错误体。
 * 出于安全考虑，认证失败、MFA 失败等对外使用固定文案，不回显异常细节以防信息泄露；
 * 每个响应都带随机 requestId 便于日志关联。
 */
@RestControllerAdvice
public class AuthExceptionHandler {
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_ERROR", "认证失败", UUID.randomUUID().toString()));
    }

    @ExceptionHandler(TooManyLoginAttemptsException.class)
    ResponseEntity<ErrorResponse> tooManyAttempts(TooManyLoginAttemptsException exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", "300")
                .body(new ErrorResponse("TOO_MANY_ATTEMPTS", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(EmailNotVerifiedException.class)
    ResponseEntity<ErrorResponse> emailNotVerified(EmailNotVerifiedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ErrorResponse("EMAIL_NOT_VERIFIED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(PasswordResetValidationException.class)
    ResponseEntity<ErrorResponse> passwordResetValidation(PasswordResetValidationException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("PASSWORD_RESET_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }
    @ExceptionHandler(EmailAlreadyExistsException.class)
    ResponseEntity<ErrorResponse> conflict(EmailAlreadyExistsException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("CONFLICT", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(UsernameAlreadyExistsException.class)
    ResponseEntity<ErrorResponse> usernameTaken(UsernameAlreadyExistsException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("USERNAME_TAKEN", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(ProfileValidationException.class)
    ResponseEntity<ErrorResponse> profileInvalid(ProfileValidationException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("PROFILE_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(PasswordChangeValidationException.class)
    ResponseEntity<ErrorResponse> passwordChangeInvalid(PasswordChangeValidationException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("PASSWORD_CHANGE_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(SessionNotFoundException.class)
    ResponseEntity<ErrorResponse> sessionNotFound(SessionNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("SESSION_NOT_FOUND", "会话不存在", UUID.randomUUID().toString()));
    }

    @ExceptionHandler(PrivacyExportNotFoundException.class)
    ResponseEntity<ErrorResponse> privacyExportNotFound(PrivacyExportNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("PRIVACY_EXPORT_NOT_FOUND", "隐私导出不存在或已失效", UUID.randomUUID().toString()));
    }

    @ExceptionHandler(DeviceNotFoundException.class)
    ResponseEntity<ErrorResponse> deviceNotFound(DeviceNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("DEVICE_NOT_FOUND", "设备不存在", UUID.randomUUID().toString()));
    }

    @ExceptionHandler(DeviceValidationException.class)
    ResponseEntity<ErrorResponse> deviceValidation(DeviceValidationException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("DEVICE_REGISTRATION_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }

    @ExceptionHandler(MfaAuthenticationException.class)
    ResponseEntity<ErrorResponse> mfaAuthentication(MfaAuthenticationException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("MFA_AUTHENTICATION_ERROR", "MFA 验证失败", UUID.randomUUID().toString()));
    }

    @ExceptionHandler(MfaNotFoundException.class)
    ResponseEntity<ErrorResponse> mfaNotFound(MfaNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("MFA_NOT_ENABLED", "MFA 未启用", UUID.randomUUID().toString()));
    }

    @ExceptionHandler(MfaAlreadyEnabledException.class)
    ResponseEntity<ErrorResponse> mfaAlreadyEnabled(MfaAlreadyEnabledException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("MFA_ALREADY_ENABLED", "MFA 已启用", UUID.randomUUID().toString()));
    }

    @ExceptionHandler(MfaCodeInvalidException.class)
    ResponseEntity<ErrorResponse> mfaCodeInvalid(MfaCodeInvalidException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("MFA_CODE_INVALID", "MFA 验证码无效", UUID.randomUUID().toString()));
    }
}
