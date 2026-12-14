package com.sinku.ratelimiter.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.time.Duration;
import java.util.function.LongSupplier;

public class FixedWindowRateLimiter implements RateLimiter {

    private final int limit;
    private final long windowMs;
    private final LongSupplier clockMs;
    private final Cache<String, WindowState> windows;

    @Autowired
    public FixedWindowRateLimiter(
            @Value("${ratelimit.fixed.limit:5}") int limit,
            @Value("${ratelimit.fixed.window-ms:10000}") long windowMs) {
        this(limit, windowMs, System::currentTimeMillis);
    }

    FixedWindowRateLimiter(int limit, long windowMs, LongSupplier clockMs) {
        this.limit = limit;
        this.windowMs = windowMs;
        this.clockMs = clockMs;
        this.windows = Caffeine.newBuilder()
                .expireAfterAccess(Duration.ofMillis(windowMs * 2))
                .maximumSize(100_000)
                .build();
    }

    @Override
    public Decision check(String key) {
        WindowState state = windows.get(key, k -> new WindowState(clockMs.getAsLong()));

        synchronized (state) {
            long now = clockMs.getAsLong();

            if (now - state.windowStart >= windowMs) {
                state.windowStart = now;
                state.count = 0;
            }

            if (state.count < limit) {
                state.count++;
                return new Decision(true, limit - state.count, 0);
            }

            long remainingMs = windowMs - (now - state.windowStart);
            long retryAfter = Math.max(1, (remainingMs + 999) / 1000);
            return new Decision(false, 0, retryAfter);
        }
    }

    private static final class WindowState {
        private long windowStart;
        private int count;

        private WindowState(long now) {
            this.windowStart = now;
        }
    }
}