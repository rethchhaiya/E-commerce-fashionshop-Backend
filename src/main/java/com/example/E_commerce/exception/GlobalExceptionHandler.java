package com.example.E_commerce.exception;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import jakarta.validation.ConstraintViolationException;

@RestControllerAdvice 
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String CONFLICT_MESSAGE = "The request conflicts with existing data";
    private static final String UNEXPECTED_ERROR_MESSAGE = "Unexpected error";

    @ExceptionHandler(DuplicateResourceException.class)
    public ResponseEntity<Map<String, Object>> handleDuplicate(DuplicateResourceException exception){

        Map<String, Object> body = new HashMap<>();
        body.put("status", 409);
        body.put("error", "Duplicate");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(ResourceNotFoundException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 404);
        body.put("error", "Not found");
        body.put("message", exception.getMessage());
        
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    // @ExceptionHandler(DuplicateSlugException.class)
    // public ResponseEntity<Map<String, Object>> handleDuplicateSlug(DuplicateSlugException exception){
    //     Map<String, Object> body = new HashMap<>();
    //     body.put("status", 409);
    //     body.put("error", "Duplicate");
    //     body.put("message", exception.getMessage());

    //     return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    // }

    @ExceptionHandler(InvalidParentCategoryException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidParent(InvalidParentCategoryException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 400);
        body.put("error", "Bad request");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    // @ExceptionHandler(DuplicateProductNameException.class)
    // public ResponseEntity<Map<String, Object>> handleDuplicateProductName(DuplicateProductNameException exception){
    //     Map<String, Object> body = new HashMap<>();
    //     body.put("status", 409);
    //     body.put("error", "Duplicate");
    //     body.put("message", exception.getMessage());

    //     return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    // }

    @ExceptionHandler(InvalidSortException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidSort(InvalidSortException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 400);
        body.put("error", "Bad request");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(CategoryHasProductsException.class)
    public ResponseEntity<Map<String, Object>> handleCategoryHasProducts(CategoryHasProductsException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 409);
        body.put("error", "Conflict");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    @ExceptionHandler(InvalidPasswordException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidPassword(InvalidPasswordException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 400);
        body.put("error", "Bad request");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidCredentials(InvalidCredentialsException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 401);
        body.put("error", "Unauthorized");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(body);
    }

    @ExceptionHandler(InvalidDiscountException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidDiscount(InvalidDiscountException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 400);
        body.put("error", "Bad request");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(InsufficientStockException.class)
    public ResponseEntity<Map<String, Object>> handleInsufficientStock(InsufficientStockException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 409);
        body.put("error", "Conflict");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    @ExceptionHandler(InvalidInventoryAdjustmentException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidInventoryAdjustment(InvalidInventoryAdjustmentException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 400);
        body.put("error", "Bad request");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(InvalidOrderRequestException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidOrderRequest(InvalidOrderRequestException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 400);
        body.put("error", "Bad request");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(InvalidOrderStateException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidOrderState(InvalidOrderStateException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 409);
        body.put("error", "Conflict");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    @ExceptionHandler(InvalidPaymentStatusException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidPaymentStatus(InvalidPaymentStatusException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 400);
        body.put("error", "Bad request");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(InvalidPaymentAmountException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidPaymentAmount(InvalidPaymentAmountException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 400);
        body.put("error", "Bad request");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(CartAlreadyConvertedException.class)
    public ResponseEntity<Map<String, Object>> handleCartAlreadyConverted(CartAlreadyConvertedException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 409);
        body.put("error", "Conflict");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    @ExceptionHandler(InvalidReviewException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidReview(InvalidReviewException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 400);
        body.put("error", "Bad request");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(InvalidShipmentStatusException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidShipmentStatus(InvalidShipmentStatusException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 400);
        body.put("error", "Bad request");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(PayWayException.class)
    public ResponseEntity<Map<String, Object>> handlePayWay(PayWayException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 502);
        body.put("error", "Bad gateway");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(body);
    }

    @ExceptionHandler(CloudinaryException.class)
    public ResponseEntity<Map<String, Object>> handleCloudinary(CloudinaryException exception){
        Map<String, Object> body = new HashMap<>();
        body.put("status", 502);
        body.put("error", "Bad gateway");
        body.put("message", exception.getMessage());

        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(body);
    }

    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request){
        return errorObjectResponse(413, "Payload too large", "Image file is too large");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleDataIntegrityViolation(DataIntegrityViolationException exception){
        log.warn("Data integrity violation", exception);

        return errorResponse(409, "Conflict", CONFLICT_MESSAGE);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, Object>> handleConstraintViolation(ConstraintViolationException exception){
        String message = exception.getConstraintViolations().stream()
            .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
            .sorted()
            .collect(Collectors.joining("; "));

        return errorResponse(400, "Bad request", message.isBlank() ? "Validation failed" : message);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request){
        String message = exception.getBindingResult().getFieldErrors().stream()
            .sorted((left, right) -> {
                int byField = left.getField().compareTo(right.getField());
                return byField != 0
                    ? byField
                    : String.valueOf(left.getDefaultMessage()).compareTo(String.valueOf(right.getDefaultMessage()));
            })
            .map((FieldError error) -> error.getField() + ": "
                + (error.getDefaultMessage() == null ? "invalid value" : error.getDefaultMessage()))
            .collect(Collectors.joining("; "));

        return errorObjectResponse(400, "Bad request", message.isBlank() ? "Validation failed" : message);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request){
        return errorObjectResponse(400, "Bad request", "Malformed or unreadable request body");
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request){
        if(exception instanceof MethodArgumentTypeMismatchException mismatch){
            return errorObjectResponse(400, "Bad request", "Invalid value for parameter '" + mismatch.getName() + "'");
        }

        return super.handleTypeMismatch(exception, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request){
        Map<String, Object> payload = errorMap(statusCode.value(), defaultErrorLabel(statusCode), defaultMessage(statusCode));

        return super.handleExceptionInternal(exception, payload, headers, statusCode, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception exception) throws Exception {
        // Let Spring Security keep producing its existing 401/403 responses unchanged.
        if(exception instanceof AccessDeniedException || exception instanceof AuthenticationException){
            throw exception;
        }

        if(isDataIntegrityViolation(exception)){
            log.warn("Data integrity violation", exception);

            return errorResponse(409, "Conflict", CONFLICT_MESSAGE);
        }

        log.error("Unexpected error", exception);

        return errorResponse(500, "Internal server error", UNEXPECTED_ERROR_MESSAGE);
    }

    private boolean isDataIntegrityViolation(Throwable exception){
        Throwable current = exception;

        for(int depth = 0; current != null && depth < 10; depth++){
            if(current instanceof DataIntegrityViolationException){
                return true;
            }
            current = current.getCause();
        }

        return false;
    }

    private Map<String, Object> errorMap(int status, String error, String message){
        Map<String, Object> body = new HashMap<>();
        body.put("status", status);
        body.put("error", error);
        body.put("message", message);

        return body;
    }

    private ResponseEntity<Map<String, Object>> errorResponse(int status, String error, String message){
        return ResponseEntity.status(status).body(errorMap(status, error, message));
    }

    private ResponseEntity<Object> errorObjectResponse(int status, String error, String message){
        return ResponseEntity.status(status).body((Object) errorMap(status, error, message));
    }

    private String defaultErrorLabel(HttpStatusCode statusCode){
        return switch(statusCode.value()){
            case 400 -> "Bad request";
            case 401 -> "Unauthorized";
            case 403 -> "Forbidden";
            case 404 -> "Not found";
            case 405 -> "Method not allowed";
            case 406 -> "Not acceptable";
            case 415 -> "Unsupported media type";
            default -> statusCode instanceof HttpStatus httpStatus ? httpStatus.getReasonPhrase() : "Error";
        };
    }

    private String defaultMessage(HttpStatusCode statusCode){
        return switch(statusCode.value()){
            case 400 -> "Bad request";
            case 404 -> "Not found";
            case 405 -> "Request method is not supported";
            case 406 -> "Not acceptable";
            case 415 -> "Unsupported media type";
            default -> statusCode instanceof HttpStatus httpStatus ? httpStatus.getReasonPhrase() : "Request failed";
        };
    }
}
