import http from 'k6/http';
import { check } from 'k6';

export const options = {
    vus: 1,
    iterations: 8,
};

// k6 header ke naam ka case badal sakta hai, isliye case-insensitive lookup
function header(res, name) {
    const key = Object.keys(res.headers).find((h) => h.toLowerCase() === name.toLowerCase());
    return key ? res.headers[key] : 'n/a';
}

export default function () {
    const res = http.get('http://localhost:8080/api/ratelimit/fixed');

    console.log(
        `${res.status} remaining=${header(res, 'X-RateLimit-Remaining')} retryAfter=${header(res, 'Retry-After')}`
    );

    check(res, {
        'status is 200 or 429': (r) => r.status === 200 || r.status === 429,
    });
}