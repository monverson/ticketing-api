package com.ticketing.config;

import com.ticketing.security.RateLimitInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.rate-limit.enabled}")
    private boolean rateLimitEnabled;

    @Value("${app.rate-limit.auth-per-minute}")
    private int authPerMinute;

    @Value("${app.rate-limit.reservations-per-minute}")
    private int reservationsPerMinute;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (!rateLimitEnabled) {
            return;
        }
        registry.addInterceptor(new RateLimitInterceptor(authPerMinute))
                .addPathPatterns("/api/auth/**");
        registry.addInterceptor(new RateLimitInterceptor(reservationsPerMinute))
                .addPathPatterns("/api/events/*/reservations");
    }
}
