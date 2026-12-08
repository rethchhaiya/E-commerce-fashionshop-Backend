package com.example.E_commerce.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import jakarta.servlet.FilterChain;

class RateLimitFilterTest {

    private static final String TOO_MANY_REQUESTS_BODY =
            "{\"status\":429,\"error\":\"Too Many Requests\","
                    + "\"message\":\"You have exceeded the request limit. Please try again later.\"}";

    private RateLimitProperties properties;
    private RateLimitFilter filter;

    @BeforeEach
    void setUp() {
        properties = new RateLimitProperties();
        properties.setEnabled(true);
        properties.setBucketTtl(Duration.ofHours(1));
        properties.setRules(List.of(
                rule("login", "POST", List.of("/api/auth/login"), 5, 5.0 / 60.0),
                rule("register", "POST", List.of("/api/auth/register"), 3, 3.0 / 60.0),
                rule("payment-create", "POST",
                        List.of("/api/payment", "/api/payway/checkout", "/api/payway/qr"), 5, 5.0 / 60.0),
                rule("general", "*", List.of("/api/**"), 60, 1.0)));

        InMemoryRateLimitStore store = new InMemoryRateLimitStore(() -> 0L, 10_000);
        filter = new RateLimitFilter(properties, store);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void allowsRequestsWithinLimit() throws Exception {
        AtomicBoolean invoked = new AtomicBoolean();

        MockHttpServletResponse response = perform(request("GET", "/api/product", "1.2.3.4"), invoked);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(invoked).isTrue();
    }

    @Test
    void rejectsRequestsOverLimitWith429Json() throws Exception {
        for (int i = 0; i < 5; i++) {
            AtomicBoolean invoked = new AtomicBoolean();
            MockHttpServletResponse response = perform(request("POST", "/api/auth/login", "1.2.3.4"), invoked);
            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(invoked).isTrue();
        }

        AtomicBoolean invoked = new AtomicBoolean();
        MockHttpServletResponse response = perform(request("POST", "/api/auth/login", "1.2.3.4"), invoked);

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(invoked).isFalse();
        assertThat(response.getContentType()).isEqualTo("application/json");
        assertThat(response.getContentAsString()).isEqualTo(TOO_MANY_REQUESTS_BODY);
        assertThat(response.getHeader("Retry-After")).isNotNull();
    }

    @Test
    void differentUnauthenticatedIpsHaveIndependentBuckets() throws Exception {
        for (int i = 0; i < 5; i++) {
            perform(request("POST", "/api/auth/login", "1.2.3.4"), new AtomicBoolean());
        }

        AtomicBoolean invoked = new AtomicBoolean();
        MockHttpServletResponse response = perform(request("POST", "/api/auth/login", "5.6.7.8"), invoked);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(invoked).isTrue();
    }

    @Test
    void differentAuthenticatedUsersHaveIndependentBuckets() throws Exception {
        authenticate(42L, "a@test.local");

        for (int i = 0; i < 60; i++) {
            perform(request("GET", "/api/product", "1.2.3.4"), new AtomicBoolean());
        }

        AtomicBoolean sameUserInvoked = new AtomicBoolean();
        MockHttpServletResponse sameUser = perform(request("GET", "/api/product", "1.2.3.4"), sameUserInvoked);
        assertThat(sameUser.getStatus()).isEqualTo(429);
        assertThat(sameUserInvoked).isFalse();

        authenticate(43L, "b@test.local");

        AtomicBoolean otherUserInvoked = new AtomicBoolean();
        MockHttpServletResponse otherUser = perform(request("GET", "/api/product", "1.2.3.4"), otherUserInvoked);
        assertThat(otherUser.getStatus()).isEqualTo(200);
        assertThat(otherUserInvoked).isTrue();
    }

    @Test
    void paymentPathsShareTheSameAuthenticatedBucket() throws Exception {
        authenticate(42L, "a@test.local");

        for (int i = 0; i < 5; i++) {
            perform(request("POST", "/api/payment", "1.2.3.4"), new AtomicBoolean());
        }

        AtomicBoolean invoked = new AtomicBoolean();
        MockHttpServletResponse response = perform(request("POST", "/api/payway/checkout", "1.2.3.4"), invoked);

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(invoked).isFalse();
    }

    @Test
    void excludedPathsAreNotRateLimited() throws Exception {
        properties.setExcludedPaths(List.of("/api/payway/callback", "/api/payway/qr/callback"));

        for (int i = 0; i < 100; i++) {
            AtomicBoolean invoked = new AtomicBoolean();
            MockHttpServletResponse response = perform(request("POST", "/api/payway/callback", "1.2.3.4"), invoked);
            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(invoked).isTrue();
        }
    }

    @Test
    void optionsRequestsAreNotRateLimited() throws Exception {
        for (int i = 0; i < 100; i++) {
            AtomicBoolean invoked = new AtomicBoolean();
            MockHttpServletResponse response = perform(request("OPTIONS", "/api/payment", "1.2.3.4"), invoked);
            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(invoked).isTrue();
        }
    }

    private MockHttpServletResponse perform(MockHttpServletRequest request, AtomicBoolean invoked) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (servletRequest, servletResponse) -> invoked.set(true);
        filter.doFilter(request, response, chain);
        return response;
    }

    private MockHttpServletRequest request(String method, String path, String remoteAddr) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr(remoteAddr);
        return request;
    }

    private void authenticate(long customerId, String email) {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "HS256")
                .claim("customerId", customerId)
                .claim("role", "USER")
                .subject(email)
                .build();

        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                jwt, AuthorityUtils.createAuthorityList("ROLE_USER"), email));
    }

    private RateLimitProperties.Rule rule(
            String name, String method, List<String> paths, long capacity, double tokensPerSecond) {
        RateLimitProperties.Rule rule = new RateLimitProperties.Rule();
        rule.setName(name);
        rule.setMethod(method);
        rule.setPaths(paths);
        rule.setCapacity(capacity);
        rule.setRefillTokens(tokensPerSecond * 60);
        rule.setRefillPeriod(Duration.ofMinutes(1));
        return rule;
    }
}
