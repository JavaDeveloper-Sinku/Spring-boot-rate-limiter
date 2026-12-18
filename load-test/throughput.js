import http from 'k6/http';
import { check } from 'k6';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const TARGET = __ENV.TARGET || 'baseline';

export const options = {
    vus: 50,
    duration: '30s',
    summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
    thresholds: {
        http_req_failed: ['rate<0.01'],
    },
};

export default function () {
    const res = http.get(`${BASE}/api/bench/${TARGET}`, {
        headers: { 'X-API-Key': `vu${__VU}-it${__ITER}` },
    });

    check(res, { 'status is 200': (r) => r.status === 200 });
}