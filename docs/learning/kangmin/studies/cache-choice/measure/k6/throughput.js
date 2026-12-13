// [측정 전용, AI 작성] 공연 상세 조회 처리량 측정.
// MODE=closed: constant-vus(VUS명이 응답 직후 바로 다음 요청). MODE=open: constant-arrival-rate(RATE건/초).
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const s503 = new Counter('status_503');
const sErr = new Counter('status_other_fail');

const BASE_URL = __ENV.BASE_URL;
const CONCERT_ID = __ENV.CONCERT_ID;
const MODE = __ENV.MODE || 'closed';
const DURATION = `${__ENV.DURATION_SECONDS || 60}s`;
const RATE = Number(__ENV.RATE || 500);
const VUS = Number(__ENV.VUS || 50);

const scenario = MODE === 'closed'
  ? { executor: 'constant-vus', vus: VUS, duration: DURATION }
  : { executor: 'constant-arrival-rate', rate: RATE, timeUnit: '1s', duration: DURATION,
      preAllocatedVUs: Math.min(RATE, 1000), maxVUs: Number(__ENV.MAX_VUS || 4000) };

export const options = {
  scenarios: { detail: scenario },
  summaryTrendStats: ['avg', 'min', 'med', 'p(95)', 'p(99)', 'max'],
};

export default function () {
  const res = http.get(`${BASE_URL}/api/v1/concerts/${CONCERT_ID}`, { tags: { api: 'detail' } });
  if (res.status === 503) s503.add(1);
  else if (res.status !== 200) sErr.add(1);
  check(res, { 'status 200': (r) => r.status === 200 });
}
