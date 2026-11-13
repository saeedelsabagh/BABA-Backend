package com.baba.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    public ResponseEntity<ApiError> handleAuthentication(org.springframework.security.core.AuthenticationException exception,HttpServletRequest request) {
        return build(HttpStatus.UNAUTHORIZED,"بيانات الدخول غير صحيحة.",request,Map.of());
    }
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccess(org.springframework.security.access.AccessDeniedException exception,HttpServletRequest request) {
        return build(HttpStatus.FORBIDDEN,"ليست لديك صلاحية لتنفيذ هذا الإجراء.",request,Map.of());
    }

    @ExceptionHandler(org.hibernate.EntityFilterException.class)
    public ResponseEntity<ApiError> handlePrivateReference(org.hibernate.EntityFilterException exception,HttpServletRequest request){return build(HttpStatus.NOT_FOUND,"السجل غير موجود أو غير متاح.",request,Map.of());}

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(
            ResourceNotFoundException exception,
            HttpServletRequest request
    ) {
        return build(HttpStatus.NOT_FOUND, "السجل المطلوب غير موجود أو تم حذفه.", request, Map.of());
    }

    @ExceptionHandler(InsufficientStockException.class)
    public ResponseEntity<ApiError> handleInsufficientStock(
            InsufficientStockException exception,
            HttpServletRequest request
    ) {
        return build(HttpStatus.CONFLICT, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(DuplicateResourceException.class)
    public ResponseEntity<ApiError> handleDuplicate(
            DuplicateResourceException exception,
            HttpServletRequest request
    ) {
        return build(HttpStatus.CONFLICT, "توجد بيانات مطابقة بالفعل. حدّث الصفحة وراجع البيانات.", request, Map.of());
    }

    @ExceptionHandler(BusinessRuleException.class)
    public ResponseEntity<ApiError> handleBusinessRule(
            BusinessRuleException exception,
            HttpServletRequest request
    ) {
        return build(HttpStatus.BAD_REQUEST, arabicMessage(exception.getMessage()), request, Map.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleInvalidRequest(
            MethodArgumentNotValidException exception,
            HttpServletRequest request
    ) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fieldError.getField(), arabicValidationMessage(fieldError.getDefaultMessage()));
        }

        return build(
                HttpStatus.BAD_REQUEST,
                "البيانات المدخلة غير صحيحة. راجع الحقول وحاول مرة أخرى.",
                request,
                errors
        );
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraintViolation(
            ConstraintViolationException exception,
            HttpServletRequest request
    ) {
        Map<String, String> errors = new LinkedHashMap<>();
        exception.getConstraintViolations().forEach(violation ->
                errors.putIfAbsent(
                        violation.getPropertyPath().toString(),
                        arabicValidationMessage(violation.getMessage())
                )
        );

        return build(
                HttpStatus.BAD_REQUEST,
                "البيانات المدخلة غير صحيحة. راجع الحقول وحاول مرة أخرى.",
                request,
                errors
        );
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataConflict(
            DataIntegrityViolationException exception,
            HttpServletRequest request
    ) {
        String cause = exception.getMostSpecificCause() == null
                ? "" : exception.getMostSpecificCause().getMessage();
        String message = cause != null && cause.toLowerCase().contains("order_number")
                ? "رقم أمر التصنيع غير صالح أو أطول من المسموح؛ حاول حفظ الأمر مرة أخرى"
                : "تعذر حفظ البيانات بسبب تعارض مع سجل موجود؛ حدّث البيانات وحاول مرة أخرى.";
        return build(
                HttpStatus.CONFLICT,
                message,
                request,
                Map.of()
        );
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<ApiError> handleConcurrencyConflict(
            ConcurrencyFailureException exception,
            HttpServletRequest request
    ) {
        return build(
                HttpStatus.CONFLICT,
                "تم تعديل السجل في نفس الوقت من مستخدم آخر. حدّث البيانات ثم حاول مرة أخرى.",
                request,
                Map.of()
        );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableRequest(
            HttpMessageNotReadableException exception,
            HttpServletRequest request
    ) {
        return build(
                HttpStatus.BAD_REQUEST,
                "بيانات الطلب ناقصة أو تنسيقها غير صحيح. راجع البيانات وحاول مرة أخرى.",
                request,
                Map.of()
        );
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiError> handleMissingRequestPart(
            MissingServletRequestPartException exception,
            HttpServletRequest request
    ) {
        return build(
                HttpStatus.BAD_REQUEST,
                "بيانات المعاملة غير مكتملة.",
                request,
                Map.of()
        );
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> handleUploadTooLarge(
            MaxUploadSizeExceededException exception,
            HttpServletRequest request
    ) {
        return build(
                HttpStatus.PAYLOAD_TOO_LARGE,
                "يجب ألا يتجاوز حجم صورة الإيصال 10 ميجابايت.",
                request,
                Map.of()
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(
            Exception exception,
            HttpServletRequest request
    ) {
        return build(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "حدث خطأ غير متوقع أثناء تنفيذ الطلب. حاول مرة أخرى.",
                request,
                Map.of()
        );
    }

    private ResponseEntity<ApiError> build(
            HttpStatus status,
            String message,
            HttpServletRequest request,
            Map<String, String> validationErrors
    ) {
        ApiError body = new ApiError(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                request.getRequestURI(),
                validationErrors
        );

        return ResponseEntity.status(status).body(body);
    }

    private String arabicMessage(String message) {
        if (message == null || message.isBlank()) {
            return "تعذر تنفيذ الطلب. راجع البيانات وحاول مرة أخرى.";
        }
        if (message.matches("(?s).*[؀-ۿ].*")) return message;
        String normalized = message.toLowerCase();
        if (normalized.contains("insufficient stock")) {
            return "الكمية المطلوبة غير متاحة في المخزن. راجع الكمية المتاحة وحاول مرة أخرى.";
        }
        if (normalized.contains("not found")) return "السجل المطلوب غير موجود أو تم حذفه.";
        if (normalized.contains("already exists") || normalized.contains("duplicate")) {
            return "توجد بيانات مطابقة بالفعل. راجع البيانات وحاول مرة أخرى.";
        }
        if (normalized.contains("required") || normalized.contains("must be")
                || normalized.contains("cannot") || normalized.contains("positive")
                || normalized.contains("choose") || normalized.contains("enter")
                || normalized.contains("select") || normalized.contains("exceed")) {
            return "البيانات المدخلة غير مكتملة أو غير صحيحة. راجع الحقول وحاول مرة أخرى.";
        }
        return "تعذر تنفيذ الطلب. حاول مرة أخرى.";
    }

    private String arabicValidationMessage(String message) {
        if (message == null || message.isBlank()) return "راجع قيمة الحقل المدخلة.";
        if (message.matches("(?s).*[؀-ۿ].*")) return message;
        String normalized = message.toLowerCase();
        if (normalized.contains("must not be null") || normalized.contains("required")) {
            return "هذا الحقل مطلوب.";
        }
        if (normalized.contains("must be at least") || normalized.contains("greater than or equal")) {
            return "القيمة أقل من الحد المسموح.";
        }
        if (normalized.contains("must not exceed") || normalized.contains("less than or equal")) {
            return "القيمة أكبر من الحد المسموح.";
        }
        if (normalized.contains("cannot be negative") || normalized.contains("must be positive")) {
            return "يجب إدخال قيمة موجبة أو صفر حسب الحقل.";
        }
        return "راجع قيمة الحقل المدخلة.";
    }
}
