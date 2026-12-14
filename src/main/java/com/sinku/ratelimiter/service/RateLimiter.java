package com.sinku.ratelimiter.service;

public interface RateLimiter {

    Decision check(String key);

    record Decision(boolean allowed, long remaining, long retryAfterSeconds){}
}
