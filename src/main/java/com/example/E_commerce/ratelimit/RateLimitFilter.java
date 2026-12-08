package com.example.E_commerce.ratelimit;

import java.io.IOException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Applies token bucket limits before authorization so rejected requests never
 * reach a controller or business service. Runs after authentication, so the
 * JWT customerId is available for per-user buckets.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();
    private static final String BUCKET_KEY_PREFIX = "ratelimit:";
    private static final String ERROR_BODY =
            "{\"status\":429,\"error\":\"Too Many Requests\","
                    + "\"message\":\"You have exceeded the request limit. Please try again later.\"}";

    private final RateLimitProperties properties;
    private final RateLimitStore store;
    private final List<RateLimitRule> rules;

    public RateLimitFilter(RateLimitProperties properties, RateLimitStore store) {
        this.properties = properties;
        this.store = store;
        this.rules = properties.getRules().stream().map(RateLimitRule::from).toList();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!properties.isEnabled() || shouldSkip(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        RateLimitRule rule = findRule(request);

        if (rule == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String identity = resolveIdentity(request);
        String bucketKey = BUCKET_KEY_PREFIX + rule.name() + ":" + identity;

        RateLimitDecision decision;

        try {
            decision = store.tryConsume(
                    bucketKey,
                    rule.capacity(),
                    rule.tokensPerSecond(),
                    properties.getBucketTtl());
        } catch (RuntimeException exception) {
            log.warn("Rate limit store is unavailable; allowing request", exception);
            filterChain.doFilter(request, response);
            return;
        }

        if (!decision.allowed()) {
            writeTooManyRequests(response, decision.retryAfterSeconds());
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean shouldSkip(HttpServletRequest request) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }

        String path = request.getRequestURI();

        for (String excludedPath : properties.getExcludedPaths()) {
            if (PATH_MATCHER.match(excludedPath, path)) {
                return true;
            }
        }

        return false;
    }

    private RateLimitRule findRule(HttpServletRequest request) {
        String method = request.getMethod();
        String path = request.getRequestURI();

        for (RateLimitRule rule : rules) {
            if (rule.matches(method, path)) {
                return rule;
            }
        }

        return null;
    }

    private String resolveIdentity(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
                Object customerId = jwtAuthentication.getToken().getClaim("customerId");

                if (customerId != null) {
                    return "user:" + customerId;
                }
            }

            return "user:" + authentication.getName();
        }

        return "ip:" + resolveClientIp(request);
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (properties.isTrustForwardedFor()) {
            String forwardedFor = request.getHeader("X-Forwarded-For");

            if (forwardedFor != null && !forwardedFor.isBlank()) {
                String firstHop = forwardedFor.split(",")[0].trim();

                if (!firstHop.isEmpty() && !"unknown".equalsIgnoreCase(firstHop)) {
                    return firstHop;
                }
            }
        }

        return request.getRemoteAddr();
    }

    private void writeTooManyRequests(HttpServletResponse response, long retryAfterSeconds) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds));
        response.getWriter().write(ERROR_BODY);
    }
}
