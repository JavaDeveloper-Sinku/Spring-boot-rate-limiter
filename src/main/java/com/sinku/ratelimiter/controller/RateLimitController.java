package com.sinku.ratelimiter.controller;

import com.sinku.ratelimiter.annotation.RateLimit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ratelimit")
public class RateLimitController {

    public record ApiResponse(String algorithm, String status, String message) {}

    @GetMapping("/fixed")
    @RateLimit(algorithm = RateLimit.Algorithm.FIXED_WINDOW, limit = 5, windowSeconds = 10)
    public ApiResponse fixed() {
        return new ApiResponse("Fixed Window", "ALLOWED", "Request processed successfully");
    }

    @GetMapping("/sliding")
    @RateLimit(algorithm = RateLimit.Algorithm.SLIDING_WINDOW, limit = 5, windowSeconds = 10)
    public ApiResponse sliding() {
        return new ApiResponse("Sliding Window", "ALLOWED", "Request processed successfully");
    }

    @GetMapping("/premium")
    @RateLimit(algorithm = RateLimit.Algorithm.SLIDING_WINDOW, limit = 100, windowSeconds = 60,
            keyBy = RateLimit.KeyType.API_KEY)
    public ApiResponse premium() {
        return new ApiResponse("Sliding Window", "ALLOWED", "Premium endpoint");
    }

    @GetMapping("/token")
    @RateLimit(algorithm = RateLimit.Algorithm.TOKEN_BUCKET, limit = 5, windowSeconds = 10)
    public ApiResponse token() {
        return new ApiResponse("Token Bucket", "ALLOWED", "Request processed successfully");
    }
}