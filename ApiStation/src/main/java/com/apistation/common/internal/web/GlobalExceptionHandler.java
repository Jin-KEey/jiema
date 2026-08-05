package com.apistation.common.internal.web;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.error.CommonErrorCode;
import com.apistation.common.api.error.ErrorCode;
import com.apistation.common.api.response.ApiErrorDetail;
import com.apistation.common.api.response.ApiResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final MessageSource messageSource;

    public GlobalExceptionHandler(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusinessException(BusinessException exception) {
        return errorResponse(exception.errorCode(), exception.getMessage(), List.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception) {
        List<ApiErrorDetail> errors = exception.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .map(error -> new ApiErrorDetail(error.getField(), resolveMessage(error)))
                .toList();
        return errorResponse(
                CommonErrorCode.VALIDATION_FAILED,
                CommonErrorCode.VALIDATION_FAILED.defaultMessage(),
                errors);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleHandlerMethodValidation(
            HandlerMethodValidationException exception) {
        if (exception.isForReturnValue()) {
            log.error(
                    "http_response_validation_failed error_type={}",
                    exception.getClass().getSimpleName());
            return errorResponse(CommonErrorCode.INTERNAL_ERROR);
        }

        Stream<ApiErrorDetail> parameterErrors = exception.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new ApiErrorDetail(parameterName(result), resolveMessage(error))));
        Stream<ApiErrorDetail> crossParameterErrors = exception.getCrossParameterValidationResults().stream()
                .map(error -> new ApiErrorDetail("request", resolveMessage(error)));
        List<ApiErrorDetail> errors = Stream.concat(parameterErrors, crossParameterErrors)
                .sorted(Comparator.comparing(ApiErrorDetail::field))
                .toList();
        return errorResponse(
                CommonErrorCode.VALIDATION_FAILED,
                CommonErrorCode.VALIDATION_FAILED.defaultMessage(),
                errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(
            ConstraintViolationException exception) {
        List<ApiErrorDetail> errors = exception.getConstraintViolations().stream()
                .sorted(Comparator.comparing(violation -> violation.getPropertyPath().toString()))
                .map(this::toErrorDetail)
                .toList();
        return errorResponse(
                CommonErrorCode.VALIDATION_FAILED,
                CommonErrorCode.VALIDATION_FAILED.defaultMessage(),
                errors);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingRequestParameter(
            MissingServletRequestParameterException exception) {
        return errorResponse(
                CommonErrorCode.INVALID_REQUEST,
                CommonErrorCode.INVALID_REQUEST.defaultMessage(),
                List.of(new ApiErrorDetail(exception.getParameterName(), "缺少必填参数")));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(
            MethodArgumentTypeMismatchException exception) {
        return errorResponse(
                CommonErrorCode.INVALID_REQUEST,
                CommonErrorCode.INVALID_REQUEST.defaultMessage(),
                List.of(new ApiErrorDetail(exception.getName(), "参数类型不正确")));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadableMessage() {
        return errorResponse(
                CommonErrorCode.INVALID_REQUEST,
                CommonErrorCode.INVALID_REQUEST.defaultMessage(),
                List.of(new ApiErrorDetail("body", "请求体格式不正确")));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleResourceNotFound() {
        return errorResponse(CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported() {
        return errorResponse(CommonErrorCode.METHOD_NOT_ALLOWED);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported() {
        return errorResponse(CommonErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthenticationException() {
        return errorResponse(CommonErrorCode.UNAUTHORIZED);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDeniedException() {
        return errorResponse(CommonErrorCode.FORBIDDEN);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpectedException(Exception exception) {
        log.error(
                "http_request_unhandled error_type={}",
                exception.getClass().getSimpleName());
        return errorResponse(CommonErrorCode.INTERNAL_ERROR);
    }

    private ResponseEntity<ApiResponse<Void>> errorResponse(ErrorCode errorCode) {
        return errorResponse(errorCode, errorCode.defaultMessage(), List.of());
    }

    private ResponseEntity<ApiResponse<Void>> errorResponse(
            ErrorCode errorCode,
            String message,
            List<ApiErrorDetail> errors) {
        return ResponseEntity
                .status(HttpStatusCode.valueOf(errorCode.httpStatus()))
                .body(ApiResponse.failure(errorCode, message, errors));
    }

    private String resolveMessage(MessageSourceResolvable error) {
        return messageSource.getMessage(error, LocaleContextHolder.getLocale());
    }

    private String parameterName(ParameterValidationResult result) {
        String name = result.getMethodParameter().getParameterName();
        return name == null || name.isBlank()
                ? "arg" + result.getMethodParameter().getParameterIndex()
                : name;
    }

    private ApiErrorDetail toErrorDetail(ConstraintViolation<?> violation) {
        String propertyPath = violation.getPropertyPath().toString();
        String field = propertyPath.isBlank() ? "request" : propertyPath;
        String message = violation.getMessage();
        return new ApiErrorDetail(field, message == null || message.isBlank() ? "参数不合法" : message);
    }
}
