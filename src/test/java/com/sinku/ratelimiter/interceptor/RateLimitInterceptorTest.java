package com.sinku.ratelimiter.interceptor;

import com.sinku.ratelimiter.controller.RateLimitController;
import com.sinku.ratelimiter.key.RateLimitKeyResolver;
import com.sinku.ratelimiter.service.RateLimiterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RateLimitInterceptorTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        var interceptor = new RateLimitInterceptor(
                new RateLimiterRegistry(), new RateLimitKeyResolver());

        mockMvc = MockMvcBuilders.standaloneSetup(new RateLimitController())
                .addInterceptors(interceptor)
                .build();
    }

    private static RequestPostProcessor fromIp(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    @Test
    void sixthRequestIsRejectedWithRetryAfter() throws Exception {
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get("/api/ratelimit/fixed").with(fromIp("10.0.0.1")))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/ratelimit/fixed").with(fromIp("10.0.0.1")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    @Test
    void remainingHeaderCountsDown() throws Exception {
        mockMvc.perform(get("/api/ratelimit/sliding").with(fromIp("10.0.0.2")))
                .andExpect(header().string("X-RateLimit-Limit", "5"))
                .andExpect(header().string("X-RateLimit-Remaining", "4"));

        mockMvc.perform(get("/api/ratelimit/sliding").with(fromIp("10.0.0.2")))
                .andExpect(header().string("X-RateLimit-Remaining", "3"));
    }

    @Test
    void differentIpsHaveIndependentLimits() throws Exception {
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get("/api/ratelimit/fixed").with(fromIp("10.0.0.3")));
        }
        mockMvc.perform(get("/api/ratelimit/fixed").with(fromIp("10.0.0.3")))
                .andExpect(status().isTooManyRequests());

        mockMvc.perform(get("/api/ratelimit/fixed").with(fromIp("10.0.0.4")))
                .andExpect(status().isOk());
    }

    @Test
    void differentEndpointsDoNotShareCounters() throws Exception {
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get("/api/ratelimit/fixed").with(fromIp("10.0.0.5")));
        }
        mockMvc.perform(get("/api/ratelimit/fixed").with(fromIp("10.0.0.5")))
                .andExpect(status().isTooManyRequests());

        mockMvc.perform(get("/api/ratelimit/sliding").with(fromIp("10.0.0.5")))
                .andExpect(status().isOk());
    }

    @Test
    void sameIpWithDifferentApiKeysGetSeparateLimits() throws Exception {
        for (int i = 0; i < 100; i++) {
            mockMvc.perform(get("/api/ratelimit/premium")
                    .with(fromIp("10.0.0.6"))
                    .header("X-API-Key", "key-A"));
        }
        mockMvc.perform(get("/api/ratelimit/premium")
                        .with(fromIp("10.0.0.6"))
                        .header("X-API-Key", "key-A"))
                .andExpect(status().isTooManyRequests());

        mockMvc.perform(get("/api/ratelimit/premium")
                        .with(fromIp("10.0.0.6"))
                        .header("X-API-Key", "key-B"))
                .andExpect(status().isOk());
    }
}