package com.sinku.ratelimiter.interceptor;

import com.sinku.ratelimiter.annotation.RateLimit;
import com.sinku.ratelimiter.key.RateLimitKeyResolver;
import com.sinku.ratelimiter.service.RateLimiter;
import com.sinku.ratelimiter.service.RateLimiterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiterRegistry registry;
    private final RateLimitKeyResolver keyResolver;

    public RateLimitInterceptor(RateLimiterRegistry registry, RateLimitKeyResolver keyResolver) {
        this.registry = registry;
        this.keyResolver = keyResolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request,
                             HttpServletResponse response,
                             Object handler) throws IOException {

        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }

        RateLimit config = method.getMethodAnnotation(RateLimit.class);
        if (config == null) {
            return true;
        }

        RateLimiter limiter = registry.get(
                config.algorithm(), config.limit(), config.windowSeconds() * 1000L);


        String endpoint = method.getBeanType().getSimpleName() + "#" + method.getMethod().getName();
        String key = endpoint + "|" + keyResolver.resolve(request, config.keyBy());

        RateLimiter.Decision decision = limiter.check(key);

        response.setHeader("X-RateLimit-Limit", String.valueOf(config.limit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));

        if (decision.allowed()) {
            return true;
        }

        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(
                "{\"status\":\"REJECTED\",\"message\":\"Rate limit exceeded\",\"retryAfterSeconds\":"
                        + decision.retryAfterSeconds() + "}");
        return false;
    }
}