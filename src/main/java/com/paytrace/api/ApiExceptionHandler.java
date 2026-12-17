package com.paytrace.api;

import com.paytrace.service.InvalidRequestException;
import com.paytrace.service.UnknownResourceException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.net.URI;
import java.util.UUID;

/**
 * Ahead of Spring Boot's problem-details advice, which otherwise answers
 * the same exceptions with its own title and detail.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "com.paytrace.api")
public class ApiExceptionHandler {

    @ExceptionHandler(UnknownResourceException.class)
    ProblemDetail notFound(UnknownResourceException ex, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "Not found", ex.getMessage(), request);
    }

    @ExceptionHandler(InvalidRequestException.class)
    ProblemDetail invalid(InvalidRequestException ex, HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Bad request", ex.getMessage(), request);
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            HttpMediaTypeNotSupportedException.class
    })
    ProblemDetail unreadable(Exception ex, HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Bad request", "Request body could not be read", request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ProblemDetail missingParameter(MissingServletRequestParameterException ex, HttpServletRequest request) {
        String detail = "seed".equals(ex.getParameterName()) ? "seed is required" : "Missing request parameter";
        return problem(HttpStatus.BAD_REQUEST, "Bad request", detail, request);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ProblemDetail missingPart(MissingServletRequestPartException ex, HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Bad request", "Upload is empty", request);
    }

    @ExceptionHandler(MultipartException.class)
    ProblemDetail multipart(MultipartException ex, HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Bad request", "Upload could not be read", request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail typeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        Class<?> required = ex.getRequiredType();
        String detail;
        if (required == UUID.class) {
            detail = "id must be a UUID";
        } else if (required == long.class || required == Long.class) {
            detail = "seed must be a number";
        } else if (required != null && required.isEnum()) {
            String token = safeToken(ex.getValue());
            String name = required.getSimpleName().toLowerCase();
            detail = token == null ? "Unknown " + name : "Unknown " + name + ": " + token;
        } else {
            detail = "Request could not be read";
        }
        return problem(HttpStatus.BAD_REQUEST, "Bad request", detail, request);
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }

    /** Keep an echoed token short and never a run of digits that could be a card number. */
    private static String safeToken(Object value) {
        if (value == null) {
            return null;
        }
        String token = String.valueOf(value).strip();
        if (token.isEmpty() || token.length() > 40 || !token.matches("[A-Za-z0-9_-]+")) {
            return null;
        }
        boolean allDigits = true;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c < '0' || c > '9') {
                allDigits = false;
                break;
            }
        }
        return allDigits ? null : token;
    }
}
