package com.example.E_commerce.ratelimit;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

    private boolean enabled = true;
    private String store = "redis";
    private boolean trustForwardedFor = false;
    private Duration bucketTtl = Duration.ofHours(1);
    private List<String> excludedPaths = new ArrayList<>();
    private List<Rule> rules = new ArrayList<>();

    @Getter
    @Setter
    public static class Rule {

        private String name;
        private String method = "*";
        private List<String> paths = new ArrayList<>();
        private long capacity = 1;
        private double refillTokens = 1;
        private Duration refillPeriod = Duration.ofMinutes(1);
    }
}
