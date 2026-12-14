package com.sinku.ratelimiter.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

    Algorithm algorithm() default Algorithm.SLIDING_WINDOW;

    int limit() default 5;

    int windowSeconds() default 10;

    KeyType keyBy() default KeyType.IP;

    enum Algorithm { FIXED_WINDOW, SLIDING_WINDOW, TOKEN_BUCKET }

    enum KeyType { IP, USER, API_KEY }
}