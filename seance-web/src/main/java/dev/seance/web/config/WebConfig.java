package dev.seance.web.config;

import dev.seance.web.guard.BodySizeLimitFilter;
import dev.seance.web.guard.RateLimitFilter;
import dev.seance.web.guard.RateLimiter;
import dev.seance.web.guard.SecurityHeadersFilter;
import java.time.Clock;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the servlet filters in their fixed order: security headers first (so every response carries
 * them, including errors written by later filters), then the rate limit, then the body size limit.
 */
@Configuration(proxyBeanMethods = false)
public class WebConfig {

    static final int SECURITY_HEADERS_ORDER = 10;
    static final int RATE_LIMIT_ORDER = 20;
    static final int BODY_SIZE_ORDER = 30;
    static final int MAX_CLIENTS = 10_000;

    @Bean
    FilterRegistrationBean<SecurityHeadersFilter> securityHeadersFilter() {
        FilterRegistrationBean<SecurityHeadersFilter> bean = new FilterRegistrationBean<>(new SecurityHeadersFilter());
        bean.addUrlPatterns("/*");
        bean.setOrder(SECURITY_HEADERS_ORDER);
        return bean;
    }

    @Bean
    FilterRegistrationBean<RateLimitFilter> rateLimitFilter(SeanceSettings settings) {
        int limit = settings.rateLimit();
        RateLimitFilter filter = new RateLimitFilter(new RateLimiter(limit, MAX_CLIENTS, Clock.systemUTC()),
                new RateLimiter(limit, MAX_CLIENTS, Clock.systemUTC()));
        FilterRegistrationBean<RateLimitFilter> bean = new FilterRegistrationBean<>(filter);
        bean.addUrlPatterns("/api/*");
        bean.setOrder(RATE_LIMIT_ORDER);
        return bean;
    }

    @Bean
    FilterRegistrationBean<BodySizeLimitFilter> bodySizeLimitFilter() {
        FilterRegistrationBean<BodySizeLimitFilter> bean = new FilterRegistrationBean<>(new BodySizeLimitFilter());
        bean.addUrlPatterns("/api/*");
        bean.setOrder(BODY_SIZE_ORDER);
        return bean;
    }
}
