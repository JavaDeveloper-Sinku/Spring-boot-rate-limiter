# Spring Boot Rate Limiter

A rate limiter for Spring Boot APIs. You put `@RateLimit` on a controller method and a Spring MVC interceptor enforces the limit before the controller runs. It has three algorithms (Fixed Window, Sliding Window, Token Bucket), and each one runs either in memory or on Redis. With Redis, several app instances share one set of counters.

Over the limit, a request gets `429 Too Many Requests` with a `Retry-After` header.

## Contents

- [Quick start](#quick-start)
- [Using `@RateLimit`](#using-ratelimit)
- [How a request flows](#how-a-request-flows)
- [Algorithms](#algorithms)
- [Redis implementation](#redis-implementation)
- [When Redis is down](#when-redis-is-down)
- [Verifying the distributed behavior](#verifying-the-distributed-behavior)
- [Load test results](#load-test-results)
- [Configuration](#configuration)
- [Tests](#tests)
- [Project layout](#project-layout)
- [Known limitations](#known-limitations)

## Quick start

Requirements: Java 21. Docker is needed only for Redis mode.

Run with the in-memory store (the default):

```bash
git clone https://github.com/JavaDeveloper-Sinku/Spring-boot-rate-limiter.git
cd Spring-boot-rate-limiter
./mvnw spring-boot:run
```

Call an endpoint seven times. The first five return `200` and the rest return `429`:

```bash
for i in 1 2 3 4 5 6 7; do curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8080/api/ratelimit/fixed; done
```

Run with Redis:

```bash
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.arguments=--ratelimit.store=redis
```

The startup log prints `Rate limiter store = redis` when Redis mode is active.

### Demo endpoints

| Endpoint | Algorithm | Limit | Key |
|---|---|---|---|
| `GET /api/ratelimit/fixed` | Fixed Window | 5 per 10 s | IP |
| `GET /api/ratelimit/sliding` | Sliding Window | 5 per 10 s | IP |
| `GET /api/ratelimit/token` | Token Bucket | capacity 5, full refill in 10 s | IP |
| `GET /api/ratelimit/premium` | Sliding Window | 100 per 60 s | `X-API-Key` header |
| `GET /api/bench/{baseline,fixed,sliding,token}` | load-test targets | 100 per 60 s (`baseline` has no limit) | `X-API-Key` header |

Every limited response carries `X-RateLimit-Limit` and `X-RateLimit-Remaining`. A `429` also carries `Retry-After` (seconds) and this body:

```json
{"status":"REJECTED","message":"Rate limit exceeded","retryAfterSeconds":7}
```

## Using `@RateLimit`

```java
@GetMapping("/orders")
@RateLimit(algorithm = RateLimit.Algorithm.TOKEN_BUCKET,
           limit = 20, windowSeconds = 60,
           keyBy = RateLimit.KeyType.API_KEY)
public List<Order> orders() { ... }
```

| Attribute | Default | Meaning |
|---|---|---|
| `algorithm` | `SLIDING_WINDOW` | `FIXED_WINDOW`, `SLIDING_WINDOW` or `TOKEN_BUCKET` |
| `limit` | `5` | Requests allowed per window (bucket capacity for Token Bucket) |
| `windowSeconds` | `10` | Window length (time to refill a full bucket for Token Bucket) |
| `keyBy` | `IP` | `IP`, `API_KEY` or `USER` |

Counters are separate per endpoint and per key, so `/fixed` and `/sliding` never share a count.

How the key is built:

- `IP`: the remote address of the request.
- `API_KEY`: the `X-API-Key` header, stored as a SHA-256 hash so the raw key is never kept in memory or Redis. If the header is missing, it falls back to the IP.
- `USER`: the authenticated principal's name. This project has no authentication, so today it always falls back to the IP. It starts working once Spring Security (or any filter that sets a principal) is added.

## How a request flows

```
request
  -> RateLimitInterceptor        reads @RateLimit from the handler method
  -> RateLimitKeyResolver        builds "Controller#method|ip:..." or "|key:<sha256>"
  -> RateLimiterRegistry         one limiter per (algorithm, limit, window)
       store=memory  -> in-memory limiter (Caffeine cache, per-key lock)
       store=redis   -> FailSafeRateLimiter -> Redis limiter (Lua script)
  -> allowed?  yes: controller runs
               no:  429 + Retry-After, controller never runs
```

All limiters implement one interface:

```java
public interface RateLimiter {
    Decision check(String key);
    record Decision(boolean allowed, long remaining, long retryAfterSeconds) {}
}
```

This is why the Redis versions plug in without touching the interceptor.

## Algorithms

| | Fixed Window | Sliding Window (log) | Token Bucket |
|---|---|---|---|
| Idea | Counter per window, reset when the window ends | Keep each request's timestamp, count those in the last N seconds | Bucket refills continuously, each request takes one token |
| Burst behavior | Up to 2x the limit around a window boundary | Never more than `limit` in any N-second span | Up to `capacity` at once, then the average rate |
| Memory per key | One counter | Up to `limit` timestamps | Two numbers |
| Use when | Cheap and simple is enough | Strict accuracy matters | Short bursts are fine |

The boundary problem is covered by a test (`RateLimiterTest`). With a limit of 5 per 10 s, send 1 request at t=0 and 4 at t=9.9 s. At t=10 s the fixed window resets and lets 5 more through, which is 9 requests in 0.1 s. The sliding window lets 1 through.

The in-memory limiters take an injectable clock, so these tests run without `Thread.sleep`. Idle keys are evicted from the Caffeine cache, and the cache is capped at 100,000 keys.

## Redis implementation

Each check is one Lua script, so the read, the decision and the write happen atomically. Two app instances cannot both see "4 of 5 used" and both allow the request.

| Algorithm | Redis structure | Key | Notes |
|---|---|---|---|
| Fixed Window | string counter | `rl:fixed:<key>` | `INCR`, then `PEXPIRE` when the count is 1, so the window starts at the first request. `PTTL` gives `Retry-After`. |
| Sliding Window | sorted set | `rl:sliding:<key>` | Score is a millisecond timestamp, member is a random UUID so two requests in the same millisecond stay distinct. `ZREMRANGEBYSCORE`, `ZCARD`, `ZADD` in one script. Rejected requests are not stored. |
| Token Bucket | hash (`tokens`, `ts`) | `rl:token:<key>` | Lazy refill on each call. A new key starts with a full bucket. |

Sliding Window and Token Bucket read the time from Redis (`TIME`), not from the app server, so instances with slightly different clocks still agree. Every key has a TTL, so idle keys remove themselves.

## When Redis is down

Redis limiters are wrapped in `FailSafeRateLimiter`. If a Redis call throws a Spring `DataAccessException`, the policy decides what happens:

| `ratelimit.on-redis-failure` | Behavior | Suits |
|---|---|---|
| `open` (default) | Skip the limit and allow the request | Public read APIs, where availability matters most |
| `closed` | Reject the request with `429` and `Retry-After: 1` | Login, OTP, payments, where an unlimited path is a risk |

Only `DataAccessException` is caught. Other exceptions are real bugs and still surface as `500`. During an outage the warning is logged at most once every 10 seconds.

What was checked:

- Unit tests cover both policies, the pass-through case and the "bugs are not swallowed" case (`FailSafeRateLimiterTest`).
- With the policy set to `open` and the Redis container stopped, every request returned `200`. The first one took about 0.34 s (the failed attempt), later ones about 4 ms. After Redis restarted, requests were counted again.

## Verifying the distributed behavior

Start two instances against the same Redis, in two terminals:

```bash
./mvnw spring-boot:run
```

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=8081
```

Send six requests, alternating between the instances. Each instance sees only three of them:

```bash
for i in 1 2 3 4 5 6; do p=$((8080 + i % 2)); curl -s -o /dev/null -w "port $p -> %{http_code}\n" http://localhost:$p/api/ratelimit/sliding; done
```

Output from a real run (the `/fixed` endpoint gave the same pattern):

```
port 8081 -> 200
port 8080 -> 200
port 8081 -> 200
port 8080 -> 200
port 8081 -> 200
port 8080 -> 429
```

With the in-memory store every request would return `200`, because each instance counts on its own. The sixth request gets `429` only because both instances read the same Redis counter.

Check the stored state right after the run (the key expires after the window):

```bash
for k in $(docker exec ratelimiter-redis redis-cli --scan --pattern 'rl:sliding:*'); do echo "$k"; docker exec ratelimiter-redis redis-cli zcard "$k"; done
```

The set holds 5 entries: the five allowed requests. The rejected sixth is not stored.

## Load test results

Tool: [k6](https://k6.io). Each run used 50 virtual users for 30 seconds against `/api/bench/*`, with the in-memory store and a new `X-API-Key` on every request, so every request creates fresh limiter state. All requests returned `200` with 0% errors.

| Target | Requests/s | Avg | p95 | p99 |
|---|---|---|---|---|
| `baseline` (no limiter) | 39,729 | 1.11 ms | 2.97 ms | 6.16 ms |
| `fixed` | 32,465 | 1.37 ms | 3.65 ms | 7.32 ms |
| `sliding` | 27,843 | 1.58 ms | 4.25 ms | 8.56 ms |
| `token` | 31,858 | 1.39 ms | 3.53 ms | 6.82 ms |

Read these with some care:

- App and k6 ran on one laptop and shared its CPU. Use the numbers to compare targets with each other, not as capacity figures.
- Each limited target was run once. The baseline ran twice (the first run was a warm-up and gave almost the same result), and the table shows the second.
- The gap to the baseline is the whole interceptor path (annotation lookup, SHA-256 of the key, cache insertion, the limiter), not only the algorithm.
- A new key per request is a hard case for the in-memory limiters. Traffic that reuses keys should cost less.

To reproduce (start the app first):

```bash
k6 run -e TARGET=fixed load-test/throughput.js
```

`TARGET` is `baseline`, `fixed`, `sliding` or `token`. `load-test/smoke.js` is a short sanity check that prints status and `Remaining` for eight requests.

## Configuration

`src/main/resources/application.yml`:

```yaml
spring:
  data:
    redis:
      host: localhost
      port: 6379
      timeout: 200ms
      connect-timeout: 200ms
 
ratelimit:
  store: memory            # memory or redis
  on-redis-failure: open   # open or closed, used only when store is redis
```

If a property is missing, the store defaults to `memory` and the failure policy to `open`. The 200 ms Redis timeouts keep a slow Redis from holding every request for long.

`docker-compose.yml` starts `redis:7-alpine` as `ratelimiter-redis` on port 6379.

## Tests

```bash
./mvnw clean test
```

- Unit tests for each in-memory limiter, using a fake clock.
- `RateLimitInterceptorTest` (MockMvc): the sixth request gets `429`, `Remaining` counts down, different IPs, endpoints and API keys have independent counters.
- Redis integration tests, one class per algorithm. Each one fires 20 threads at the same key and asserts that exactly `limit` requests were allowed.
- `FailSafeRateLimiterTest`: the open and closed policies.

The Redis tests need Redis on `localhost:6379` and skip themselves if it is not reachable. Run `docker compose up -d` first, and check that the summary says `Skipped: 0`. A build can pass with those tests skipped.

## Project layout

```
src/main/java/com/sinku/ratelimiter/
  annotation/    RateLimit
  config/        WebConfig                      registers the interceptor on /api/**
  controller/    RateLimitController, BenchController
  interceptor/   RateLimitInterceptor
  key/           RateLimitKeyResolver
  redis/         RedisFixedWindowRateLimiter, RedisSlidingWindowRateLimiter,
                 RedisTokenBucketRateLimiter
  service/       RateLimiter, FixedWindowRateLimiter, SlidingWindowRateLimiter,
                 TokenBucketRateLimiter, RateLimiterRegistry, FailSafeRateLimiter
docker-compose.yml
load-test/       smoke.js, throughput.js
```

## Known limitations

- `keyBy = USER` falls back to the IP until the app has authentication.
- Behind a reverse proxy, `getRemoteAddr()` returns the proxy's address, so all clients would share one counter. Setting `server.forward-headers-strategy=framework` fixes that, but only when the app is reachable solely through a proxy you trust. Otherwise a client can spoof `X-Forwarded-For` and dodge the limit.
- While Redis is down, each request can wait up to the 200 ms timeout before the fail-safe path answers. A circuit breaker would remove that wait. It is not implemented.
- `closed` responds with `429`. `503` would describe a server-side failure more accurately.
- Tested against a single Redis node only.
- In-memory mode keeps state per instance, so running several instances in that mode multiplies the effective limit.

This project is available for learning and educational purposes.
 