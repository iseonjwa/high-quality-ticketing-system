// 응모 락 비교 실험. 응모 API를 서비스에 직접 부른다(Gateway 없음). 초당 RATES 단계를 차례로 돌리고,
// 사용자의 DUP_RATIO는 다른 멱등키로 동시에 2건을 보낸다(http.batch). 사용자 ID는 USER_BASE부터 반복마다 새로 쓴다.
import http from 'k6/http';
import exec from 'k6/execution';
import { Counter, Trend } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://app:8082';
const LOTTERY_ID = __ENV.LOTTERY_ID;
const USER_BASE = Number(__ENV.USER_BASE || 1000000);
const DUP_RATIO = Number(__ENV.DUP_RATIO || 0.1);
const RATES = (__ENV.RATES || '100,400,800').split(',').map(Number);
const STAGE_SECONDS = Number(__ENV.STAGE_SECONDS || 30);
const GAP_SECONDS = Number(__ENV.GAP_SECONDS || 5);
// 응답을 이 이름으로 묶는다. 목록에 없으면 other로 세고 본문 일부를 로그로 남긴다.
const CODES = ['201', '409:LOTTERY_ALREADY_ENTERED', '409:LOTTERY_ENTRY_LOCK_TIMEOUT',
  '503:LOTTERY_ENTRY_LOCK_UNAVAILABLE', '503:SERVICE_UNAVAILABLE', '500:INTERNAL_SERVER_ERROR', 'network', 'other'];

const entryDuration = new Trend('entry_duration', true);
const entryResults = new Counter('entry_results');

const scenarios = {};
RATES.forEach((rate, index) => {
  scenarios[`r${rate}`] = {
    executor: 'constant-arrival-rate', rate, timeUnit: '1s', duration: `${STAGE_SECONDS}s`,
    startTime: `${index * (STAGE_SECONDS + GAP_SECONDS)}s`,
    preAllocatedVUs: Math.max(50, rate / 2), maxVUs: 3000,
    env: { STAGE: String(rate) },
  };
});

// 태그별 하위 지표가 요약에 나오도록 항상 통과하는 임계값을 단다.
const thresholds = {};
RATES.forEach((rate) => {
  thresholds[`entry_duration{stage:${rate}}`] = ['p(95)>=0'];
  thresholds[`entry_duration{stage:${rate},kind:dup}`] = ['p(95)>=0'];
  CODES.forEach((code) => { thresholds[`entry_results{stage:${rate},code:${code}}`] = ['count>=0']; });
  thresholds[`dropped_iterations{scenario:r${rate}}`] = ['count>=0'];
});

export const options = {
  scenarios,
  thresholds,
  discardResponseBodies: false,
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

function uuid() {
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = Math.random() * 16 | 0;
    return (c === 'x' ? r : (r & 0x3 | 0x8)).toString(16);
  });
}

function request(userId) {
  return ['POST', `${BASE_URL}/api/v1/lotteries/${LOTTERY_ID}/entries`, JSON.stringify({ quantity: 1 }), {
    headers: {
      'Content-Type': 'application/json', 'Idempotency-Key': uuid(),
      'X-User-Id': String(userId), 'X-User-Role': 'USER',
    },
    timeout: '10s',
  }];
}

function codeOf(res) {
  if (res.status === 201) return '201';
  if (res.status === 0) return 'network';
  let code = `${res.status}:unparsed`;
  try {
    code = `${res.status}:${JSON.parse(res.body).code}`;
  } catch (e) { /* 아래에서 other로 센다 */ }
  if (CODES.includes(code)) return code;
  console.warn(`other response ${code} ${String(res.body).slice(0, 200)}`);
  return 'other';
}

export default function () {
  const stage = __ENV.STAGE;
  const userId = USER_BASE + exec.scenario.iterationInTest + Number(stage) * 100000;
  const dup = Math.random() < DUP_RATIO;
  const responses = dup ? http.batch([request(userId), request(userId)]) : [http.post(...request(userId).slice(1))];
  for (const res of responses) {
    const tags = { stage, kind: dup ? 'dup' : 'single', code: codeOf(res) };
    entryDuration.add(res.timings.duration, tags);
    entryResults.add(1, tags);
  }
}
