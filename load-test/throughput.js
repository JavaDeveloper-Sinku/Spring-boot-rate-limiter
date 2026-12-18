import http from 'k6/http';
import { check } from 'k6';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const TARGET = __ENV.TARGET || 'baseline';
const KEYS = parseInt(__ENV.KEYS || '0');   // 0 = har request ki nayi key

export const options = {
    vus: 50,
    duration: '30s',
    summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
    thresholds: { http_req_failed: ['rate<0.01'] },
};

export default function () {
    const id = KEYS > 0
        ? `k${Math.floor(Math.random() * KEYS)}`
        : `vu${__VU}-it${__ITER}`;

    const res = http.get(`${BASE}/api/bench/${TARGET}`, {
        headers: { 'X-API-Key': id },
    });

    check(res, { 'status is 200': (r) => r.status === 200 });
}