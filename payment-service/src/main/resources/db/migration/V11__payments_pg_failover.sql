-- 서버 쪽 대체 PG(모의) 전환을 기록한다. 결제가 어느 PG에서 어느 PG로 왜 옮겨 갔는지 남겨 환불·대사·운영 조회가 실제 PG를 알게 한다
ALTER TABLE payments DROP CONSTRAINT ck_payments_pg_provider;
ALTER TABLE payments ADD CONSTRAINT ck_payments_pg_provider CHECK (pg_provider IN ('MOCK', 'TOSS', 'MOCK_ALT'));
-- 전환하지 않은 결제는 둘 다 NULL이다
ALTER TABLE payments ADD COLUMN pg_failover_from VARCHAR(10);
ALTER TABLE payments ADD COLUMN pg_failover_reason VARCHAR(30);
ALTER TABLE payments ADD CONSTRAINT ck_payments_pg_failover_from
    CHECK (pg_failover_from IS NULL OR pg_failover_from IN ('MOCK', 'TOSS', 'MOCK_ALT'));
