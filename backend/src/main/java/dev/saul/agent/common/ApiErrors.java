package dev.saul.agent.common;

import static java.util.stream.Collectors.joining;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps every error to one JSON shape: { "error": "<code>", "message": "<text>" }. Extends Spring's handler so its own
 * errors (unknown path, wrong method, bad path variable, ResponseStatusException) keep their 4xx status instead of
 * falling into the 500 catch-all.
 */
@RestControllerAdvice
public class ApiErrors extends ResponseEntityExceptionHandler {

    public record ApiError(String error, String message) {}

    private static final Log log = LogFactory.getLog(ApiErrors.class);

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String fields = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .collect(joining("; "));
        return ResponseEntity.badRequest().body(new ApiError("validation_failed", fields));
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.badRequest().body(new ApiError("invalid_body", "Request body is not valid JSON."));
    }

    /** Every other error Spring knows the status of, including ResponseStatusException with its reason. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        String message;
        if (e instanceof ResponseStatusException rse && rse.getReason() != null) {
            message = rse.getReason(); // our own messages from services and controllers
        } else if (body instanceof ProblemDetail problem && problem.getDetail() != null) {
            message = problem.getDetail();
        } else {
            message = status.getReasonPhrase() + ".";
        }
        return ResponseEntity.status(status)
                .headers(headers) // keeps Allow on 405
                .body(new ApiError(status.name().toLowerCase(), message));
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    ApiError unexpected(Exception e) {
        log.error("Unhandled error", e);
        return new ApiError("internal_error", "Something went wrong. Try again.");
    }
}
