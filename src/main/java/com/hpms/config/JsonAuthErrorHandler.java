package com.hpms.config;

import com.hpms.exception.BaseErrorCode;
import com.hpms.exception.SystemErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Renders security-filter rejections (which never reach {@code @RestControllerAdvice})
 * in the standard {@code BaseResponse} error shape.
 */
@Component
public class JsonAuthErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        write(response, HttpStatus.UNAUTHORIZED, SystemErrorCode.UNAUTHORIZED,
                SystemErrorCode.UNAUTHORIZED.message());
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        write(response, HttpStatus.FORBIDDEN, SystemErrorCode.FORBIDDEN,
                SystemErrorCode.FORBIDDEN.message());
    }

    /** Writes a security rejection response in the standard {@code BaseResponse} JSON format. */
    static void writeError(HttpServletResponse response, HttpStatus status,
                           BaseErrorCode errorCode, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        // Fixed, JSON-safe literals only: nothing from the request is echoed back.
        response.getWriter().write("{\"timestamp\":\"" + Instant.now()
                + "\",\"status\":" + status.value()
                + ",\"success\":false,\"errorCode\":\"" + errorCode.code()
                + "\",\"message\":\"" + message + "\"}");
    }

    private static void write(HttpServletResponse response, HttpStatus status,
                              SystemErrorCode errorCode, String message) throws IOException {
        writeError(response, status, errorCode, message);
    }
}
