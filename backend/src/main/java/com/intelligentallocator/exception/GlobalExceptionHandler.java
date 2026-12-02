package com.intelligentallocator.exception;

import jakarta.validation.ConstraintViolationException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.intelligentallocator.security.BodyLimitFilter;
import com.intelligentallocator.security.ClientContextFilter;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Every error leaves the API as {"detail": "..."} - the shape the React client reads in extractErrorMessage(). */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static ResponseEntity<Map<String, Object>> body(HttpStatus status, String detail) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("detail", detail);
        return ResponseEntity.status(status).body(m);
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, Object>> api(ApiException ex) {
        HttpHeaders headers = new HttpHeaders();
        ex.getHeaders().forEach(headers::add);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("detail", ex.getMessage());
        return ResponseEntity.status(ex.getStatus()).headers(headers).body(m);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, Object>> invalid(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
            .map(e -> snake(e.getField()) + ": " + e.getDefaultMessage()).distinct().collect(Collectors.joining("; "));
        return body(HttpStatus.UNPROCESSABLE_ENTITY, detail.isBlank() ? "Invalid request" : detail);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<Map<String, Object>> methodValidation(HandlerMethodValidationException ex) {
        return body(HttpStatus.UNPROCESSABLE_ENTITY, "The request is not valid. Check the values you sent.");
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<Map<String, Object>> constraint(ConstraintViolationException ex) {
        String detail = ex.getConstraintViolations().stream().map(v -> {
            String path = v.getPropertyPath().toString();
            return snake(path.substring(path.lastIndexOf('.') + 1)) + ": " + v.getMessage();
        }).distinct().collect(Collectors.joining("; "));
        return body(HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class,
        MissingServletRequestPartException.class})
    ResponseEntity<Map<String, Object>> unreadable(Exception ex) {
        if (BodyLimitFilter.causedByTooLarge(ex)) return body(HttpStatus.PAYLOAD_TOO_LARGE, "The request is too large.");
        return body(HttpStatus.UNPROCESSABLE_ENTITY, "The request is not valid. Check the values you sent.");
    }

    /** The request firewall refuses hostile requests (odd parameter names, encoded slashes ...). That is the client's mistake, never a server error. */
    @ExceptionHandler(RequestRejectedException.class)
    ResponseEntity<Map<String, Object>> rejected(RequestRejectedException ex) {
        log.debug("request rejected by the firewall: {}", ex.getMessage());
        return body(HttpStatus.BAD_REQUEST, "The request is not valid.");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Map<String, Object>> denied(AccessDeniedException ex) {
        return body(HttpStatus.FORBIDDEN, "Your account type cannot do this.");
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<Map<String, Object>> multipart(MultipartException ex) {
        if (ex instanceof MaxUploadSizeExceededException || BodyLimitFilter.causedByTooLarge(ex)) return body(HttpStatus.PAYLOAD_TOO_LARGE, "That file is too large.");
        log.warn("multipart request could not be parsed", ex);       // the cause (temp folder, truncated body ...) is in the log, not in the answer
        return body(HttpStatus.UNPROCESSABLE_ENTITY, "The upload could not be read. Try again with the file attached.");
    }

    @ExceptionHandler({CannotCreateTransactionException.class, DataAccessResourceFailureException.class})
    ResponseEntity<Map<String, Object>> databaseDown(Exception ex) {
        log.error("database unavailable", ex);
        return body(HttpStatus.SERVICE_UNAVAILABLE, "The database is not reachable right now. Please try again in a moment.");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Map<String, Object>> tooLarge(MaxUploadSizeExceededException ex) {
        return body(HttpStatus.PAYLOAD_TOO_LARGE, "That file is too large.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<Map<String, Object>> method(HttpRequestMethodNotSupportedException ex) {
        return body(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Map<String, Object>> media(HttpMediaTypeNotSupportedException ex) {
        return body(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported content type");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Map<String, Object>> noResource(NoResourceFoundException ex) {
        return body(HttpStatus.NOT_FOUND, "Not found");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, Object>> integrity(DataIntegrityViolationException ex) {
        log.warn("data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return body(HttpStatus.CONFLICT, "That conflicts with data that already exists. Refresh and try again.");
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    ResponseEntity<Map<String, Object>> lock(PessimisticLockingFailureException ex) {
        return body(HttpStatus.CONFLICT, "Someone else is changing the same data right now. Please try again.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> other(Exception ex) {
        if (BodyLimitFilter.causedByTooLarge(ex)) return body(HttpStatus.PAYLOAD_TOO_LARGE, "The request is too large.");
        log.error("unhandled error", ex);
        String ref = MDC.get(ClientContextFilter.MDC_KEY);          // the same id is in every log line of this request: quote it when reporting a problem
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "The server had a problem. Please try again." + (ref == null ? "" : " (Reference: " + ref + ")"));
    }

    private static String snake(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase();
    }
}
