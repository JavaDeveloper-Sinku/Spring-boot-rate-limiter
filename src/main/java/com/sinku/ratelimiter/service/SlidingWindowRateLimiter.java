package com.sinku.ratelimiter.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;

public class SlidingWindowRateLimiter implements RateLimiter {

    private final int limit;
    private final long windowMs;
    private final LongSupplier clockMs;
    private final Cache<String, WindowState> windows;

    @Autowired
    public SlidingWindowRateLimiter(
            @Value("${ratelimit.sliding.limit:5}") int limit,
            @Value("${ratelimit.sliding.window-ms:10000}") long windowMs) {
        this(limit, windowMs, System::currentTimeMillis);
    }

    SlidingWindowRateLimiter(int limit, long windowMs, LongSupplier clockMs) {
        this.limit = limit;
        this.windowMs = windowMs;
        this.clockMs = clockMs;

        this.windows = Caffeine.newBuilder()
                .expireAfterAccess(Duration.ofMillis(windowMs))
                .maximumSize(100_000)
                .build();
    }

    @Override
    public Decision check(String key) {
        WindowState state = windows.get(key, k -> new WindowState());

        synchronized (state) {
            long now = clockMs.getAsLong();
            long cutoff = now - windowMs;

            while (!state.timestamps.isEmpty() && state.timestamps.peekFirst() <= cutoff) {
                state.timestamps.removeFirst();
            }

            if (state.timestamps.size() < limit) {
                state.timestamps.addLast(now);
                return new Decision(true, limit - state.timestamps.size(), 0);
            }

            long remainingMs = state.timestamps.peekFirst() + windowMs - now;
            long retryAfter = Math.max(1, (remainingMs + 999) / 1000);
            return new Decision(false, 0, retryAfter);
        }
    }

    private static final class WindowState {
        private final Deque<Long> timestamps = new ArrayDeque<>();
    }
}