package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.system.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.UUID;

/**
 * 权益/积分模块的异常到 HTTP 响应的统一映射。
 *
 * <p>每个异常映射为固定错误码与状态码：认证失败 401；积分不足、管理员调整与计费规则校验失败 422；
 * 流水分页等参数校验失败 400。响应体 traceId 为随机 UUID，便于与日志关联。</p>
 */
@RestControllerAdvice
public class EntitlementExceptionHandler {
    /** 未登录/认证失败 → 401 AUTHENTICATION_REQUIRED。 */
    @ExceptionHandler(AuthenticationFailureException.class)
    ResponseEntity<ErrorResponse> authentication(AuthenticationFailureException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("AUTHENTICATION_REQUIRED", exception.getMessage(), UUID.randomUUID().toString()));
    }

    /** 积分不足 → 422 POINTS_INSUFFICIENT，消息附带所需与可用积分。 */
    @ExceptionHandler(PointsInsufficientException.class)
    ResponseEntity<ErrorResponse> pointsInsufficient(PointsInsufficientException exception) {
        String message = exception.getMessage() + "：需要 " + exception.required().stripTrailingZeros().toPlainString()
                + "，可用 " + exception.available().stripTrailingZeros().toPlainString();
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("POINTS_INSUFFICIENT", message, UUID.randomUUID().toString()));
    }

    /** 管理员积分调整校验失败 → 422 POINTS_ADMIN_ADJUSTMENT_INVALID。 */
    @ExceptionHandler(PointsAdminAdjustmentException.class)
    ResponseEntity<ErrorResponse> adminAdjustmentInvalid(PointsAdminAdjustmentException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("POINTS_ADMIN_ADJUSTMENT_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }

    /** 计费规则校验失败 → 422 POINTS_PRICING_INVALID。 */
    @ExceptionHandler(AdminPointsPricingException.class)
    ResponseEntity<ErrorResponse> adminPricingInvalid(AdminPointsPricingException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("POINTS_PRICING_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }

    /** 其余非法入参（IllegalArgumentException 兜底）→ 422，复用管理员调整错误码。 */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErrorResponse> invalidRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse("POINTS_ADMIN_ADJUSTMENT_INVALID", exception.getMessage(), UUID.randomUUID().toString()));
    }

    /** 积分流水分页参数非法 → 400 VALIDATION_ERROR。 */
    @ExceptionHandler(PointsLedgerValidationException.class)
    ResponseEntity<ErrorResponse> ledgerInvalid(PointsLedgerValidationException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("VALIDATION_ERROR", exception.getMessage(), UUID.randomUUID().toString()));
    }
}
