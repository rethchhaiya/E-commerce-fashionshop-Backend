package com.example.E_commerce.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.server.ResponseStatusException;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void unexpectedExceptionReturnsGeneric500WithoutLeakingMessage() throws Exception {
        ResponseEntity<Map<String, Object>> response =
            handler.handleUnexpected(new RuntimeException("secret internal detail"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody())
            .containsEntry("status", 500)
            .containsEntry("error", "Internal server error")
            .containsEntry("message", "Unexpected error");
        assertThat(response.getBody().toString()).doesNotContain("secret internal detail");
    }

    @Test
    void responseStatusExceptionKeepsItsStatus() throws Exception {
        ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest());

        ResponseEntity<Object> response = handler.handleException(
            new ResponseStatusException(HttpStatus.I_AM_A_TEAPOT, "teapot"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.I_AM_A_TEAPOT);
        assertThat(response.getBody()).isInstanceOf(Map.class);
        assertThat(((Map<?, ?>) response.getBody()).get("status")).isEqualTo(418);
    }
}
