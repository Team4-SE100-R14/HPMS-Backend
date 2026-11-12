package com.hpms.exception;

import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
    }

    @Test
    @DisplayName("Should handle BaseException and return standard error BaseResponse")
    void shouldHandleBaseException() {
        BaseException ex = new BaseException(SystemErrorCode.RESOURCE_NOT_FOUND, "Patient profile not found");

        ResponseEntity<BaseResponse<Object>> response = handler.handleBaseException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(404);
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().errorCode()).isEqualTo("SYS_003");
        assertThat(response.getBody().message()).isEqualTo("Patient profile not found");
        assertThat(response.getBody().pagination()).isNull();
        assertThat(response.getBody().timestamp()).isNotNull();
    }

    @Test
    @DisplayName("Should handle AccessDeniedException and return 403 Forbidden")
    void shouldHandleAccessDeniedException() {
        AccessDeniedException ex = new AccessDeniedException("Access is denied");

        ResponseEntity<BaseResponse<Object>> response = handler.handleAccessDeniedException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(403);
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().errorCode()).isEqualTo("SYS_009");
    }

    @Test
    @DisplayName("Should handle AuthenticationException and return 401 Unauthorized")
    void shouldHandleAuthenticationException() {
        BadCredentialsException ex = new BadCredentialsException("Bad credentials");

        ResponseEntity<BaseResponse<Object>> response = handler.handleAuthenticationException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(401);
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().errorCode()).isEqualTo("SYS_008");
    }

    @Test
    @DisplayName("Should handle AppException with fallback error code resolution")
    void shouldHandleAppExceptionWithFallback() {
        AppException ex = new AppException(409, "Duplicate appointment booking detected");

        ResponseEntity<BaseResponse<Object>> response = handler.handleBaseException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(409);
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().errorCode()).isEqualTo("SYS_007");
        assertThat(response.getBody().message()).isEqualTo("Duplicate appointment booking detected");
        assertThat(response.getBody().pagination()).isNull();
    }

    @Test
    @DisplayName("Should handle generic unhandled Exception safely")
    void shouldHandleGenericExceptionSafely() {
        Exception ex = new RuntimeException("NullPointerException in calculation");

        ResponseEntity<BaseResponse<Object>> response = handler.handleGenericException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(500);
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().errorCode()).isEqualTo("SYS_001");
        assertThat(response.getBody().message()).isEqualTo(SystemErrorCode.INTERNAL_ERROR.message());
        assertThat(response.getBody().pagination()).isNull();
    }

    @Test
    @DisplayName("Should build success BaseResponse correctly")
    void shouldBuildSuccessBaseResponse() {
        BaseResponse<String> successResponse = BaseResponse.ok("Operation completed", "Payload data");

        assertThat(successResponse.status()).isEqualTo(200);
        assertThat(successResponse.success()).isTrue();
        assertThat(successResponse.message()).isEqualTo("Operation completed");
        assertThat(successResponse.data()).isEqualTo("Payload data");
        assertThat(successResponse.errorCode()).isNull();
        assertThat(successResponse.pagination()).isNull();
    }

    @Test
    @DisplayName("Should build paged success BaseResponse correctly")
    void shouldBuildPagedSuccessBaseResponse() {
        PaginationMeta pagination = PaginationMeta.of(0, 10, 25);
        BaseResponse<List<String>> pagedResponse = BaseResponse.okPaged("Items retrieved", List.of("item1", "item2"), pagination);

        assertThat(pagedResponse.status()).isEqualTo(200);
        assertThat(pagedResponse.success()).isTrue();
        assertThat(pagedResponse.data()).containsExactly("item1", "item2");
        assertThat(pagedResponse.pagination()).isNotNull();
        assertThat(pagedResponse.pagination().page()).isEqualTo(0);
        assertThat(pagedResponse.pagination().size()).isEqualTo(10);
        assertThat(pagedResponse.pagination().totalElements()).isEqualTo(25);
        assertThat(pagedResponse.pagination().totalPages()).isEqualTo(3);
        assertThat(pagedResponse.pagination().hasNext()).isTrue();
        assertThat(pagedResponse.pagination().hasPrevious()).isFalse();
    }
}

