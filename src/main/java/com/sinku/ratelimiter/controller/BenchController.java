package com.sinku.ratelimiter.controller;

import com.sinku.ratelimiter.annotation.RateLimit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/bench")
public class BenchController {

    public record BenchResponse(String target) {}

    @GetMapping("/baseline")
    public BenchResponse baseline() {
        return new BenchResponse("baseline");
    }

    @GetMapping("/fixed")
    @RateLimit(algorithm = RateLimit.Algorithm.FIXED_WINDOW, limit = 100, windowSeconds = 60,
            keyBy = RateLimit.KeyType.API_KEY)
    public BenchResponse fixed() {
        return new BenchResponse("fixed");
    }

    @GetMapping("/sliding")
    @RateLimit(algorithm = RateLimit.Algorithm.SLIDING_WINDOW, limit = 100, windowSeconds = 60,
            keyBy = RateLimit.KeyType.API_KEY)
    public BenchResponse sliding() {
        return new BenchResponse("sliding");
    }

    @GetMapping("/token")
    @RateLimit(algorithm = RateLimit.Algorithm.TOKEN_BUCKET, limit = 100, windowSeconds = 60,
            keyBy = RateLimit.KeyType.API_KEY)
    public BenchResponse token() {
        return new BenchResponse("token");
    }
}