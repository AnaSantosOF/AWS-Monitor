package com.awsmonitor.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.time.Instant;

/**
 * Global exception handler producing RFC 7807 Problem Details JSON.
 *
 * <p>Example response:
 * <pre>
 * {
 *   "type": "https://awsmonitor.io/errors/resource-not-found",
 *   "title": "Resource Not Found",
 *   "status": 404,
 *   "detail": "EC2 instance i-0abc123 was not found",
 *   "timestamp": "2024-03-10T12:00:00Z"
 * }
 * </pre>
 */
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex, WebRequest request) {
        log.debug("Resource not found: {}", ex.getMessage());
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setType(URI.create("https://awsmonitor.io/errors/resource-not-found"));
        problem.setTitle("Resource Not Found");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(AwsClientException.class)
    public ProblemDetail handleAwsError(AwsClientException ex) {
        log.error("AWS API error: {}", ex.getMessage());
        var problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, "AWS API temporarily unavailable");
        problem.setType(URI.create("https://awsmonitor.io/errors/aws-unavailable"));
        problem.setTitle("AWS Service Unavailable");
        problem.setProperty("timestamp", Instant.now());
        problem.setProperty("awsMessage", ex.getMessage());
        return problem;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleGeneral(Exception ex, WebRequest request) {
        log.error("Unhandled exception", ex);
        var problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");
        problem.setType(URI.create("https://awsmonitor.io/errors/internal-error"));
        problem.setTitle("Internal Server Error");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }
}
