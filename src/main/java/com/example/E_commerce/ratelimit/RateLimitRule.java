package com.example.E_commerce.ratelimit;

import java.util.List;

import org.springframework.util.AntPathMatcher;

public record RateLimitRule(
        String name,
        String method,
        List<String> paths,
        long capacity,
        double tokensPerSecond) {

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    public static RateLimitRule from(RateLimitProperties.Rule rule) {
        double periodNanos = rule.getRefillPeriod() == null ? 0 : rule.getRefillPeriod().toNanos();

        if (rule.getName() == null || rule.getName().isBlank()) {
            throw new IllegalArgumentException("Rate limit rule name must not be blank");
        }
        if (rule.getPaths() == null || rule.getPaths().isEmpty()) {
            throw new IllegalArgumentException("Rate limit rule " + rule.getName() + " must configure at least one path");
        }
        if (rule.getCapacity() < 1) {
            throw new IllegalArgumentException("Rate limit rule " + rule.getName() + " capacity must be at least 1");
        }
        if (rule.getRefillTokens() <= 0 || periodNanos <= 0) {
            throw new IllegalArgumentException(
                    "Rate limit rule " + rule.getName() + " refill-tokens and refill-period must be positive");
        }

        double tokensPerSecond = rule.getRefillTokens() / (periodNanos / 1_000_000_000.0);

        return new RateLimitRule(
                rule.getName(),
                rule.getMethod(),
                List.copyOf(rule.getPaths()),
                rule.getCapacity(),
                tokensPerSecond);
    }

    public boolean matches(String httpMethod, String requestPath) {
        if (!methodMatches(httpMethod)) {
            return false;
        }

        for (String path : paths) {
            if (PATH_MATCHER.match(path, requestPath)) {
                return true;
            }
        }

        return false;
    }

    private boolean methodMatches(String httpMethod) {
        return method == null || method.isBlank() || "*".equals(method)
                || method.equalsIgnoreCase(httpMethod);
    }
}
