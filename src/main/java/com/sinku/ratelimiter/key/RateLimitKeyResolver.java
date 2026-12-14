package com.sinku.ratelimiter.key;

import com.sinku.ratelimiter.annotation.RateLimit;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.util.HexFormat;

@Component
public class RateLimitKeyResolver {

    public String resolve(HttpServletRequest request, RateLimit.KeyType type) {
        String ipKey = "ip:" + request.getRemoteAddr();

        return switch (type) {
            case IP -> ipKey;

            case USER -> {
                Principal principal = request.getUserPrincipal();

                yield principal != null ? "user:" + principal.getName() : ipKey;
            }

            case API_KEY -> {
                String apiKey = request.getHeader("X-API-Key");
                yield (apiKey != null && !apiKey.isBlank())
                        ? "key:" + sha256(apiKey)
                        : ipKey;
            }
        };
    }


    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}