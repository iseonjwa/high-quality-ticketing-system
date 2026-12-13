// [측정 전용] 발생기 포화 확인. G1(g1-gateway-auth.js)과 같은 요청 한 건 일(토큰 캐시, Authorization 헤더, GET, 결과 집계)을
// 바로 200을 주는 nginx에 보낸다. 서버가 거의 일을 안 하므로 목표 속도를 못 내거나 dropped가 생기면 발생기 한계다.
import http from 'k6/http';
import { check } from 'k6';
import { Counter, Trend } from 'k6/metrics';
import { numberEnv } from '../lib/env.js';
import { accessToken, userIdOf } from '../lib/tokens.js';
import { authHeaders, url } from '../lib/http.js';

const USERS = numberEnv('USERS', 10000);
const STAGES = (__ENV.STAGES || '1000,2000,3000').split(',').map(Number);
const STAGE_SECONDS = numberEnv('STAGE_SECONDS', 30);
const stages = [];
for (const rate of STAGES) {
  stages.push({ target: rate, duration: '5s' }, { target: rate, duration: `${STAGE_SECONDS}s` });
}
const authDuration = new Trend('auth_path_duration', true);
const authResults = new Counter('auth_path_results');

export const options = {
  scenarios: {
    g: {
      executor: 'ramping-arrival-rate', startRate: 100, timeUnit: '1s', stages,
      preAllocatedVUs: numberEnv('PRE_VUS', 500), maxVUs: numberEnv('MAX_VUS', 3000),
    },
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(95)', 'p(99)', 'max'],
};
const tokens = {};
export default function () {
  const index = Math.floor(Math.random() * USERS);
  if (!tokens[index]) {
    tokens[index] = accessToken(userIdOf(index));
  }
  const res = http.get(url('/api/v1/schedules/1/queue/me'), { headers: authHeaders(tokens[index]), tags: { api: 'auth_path' } });
  const result = res.status === 200 ? 'ok' : 'fail';
  authDuration.add(res.timings.duration, { result });
  authResults.add(1, { result, status: String(res.status) });
  check(res, { '200': (r) => r.status === 200 });
}
