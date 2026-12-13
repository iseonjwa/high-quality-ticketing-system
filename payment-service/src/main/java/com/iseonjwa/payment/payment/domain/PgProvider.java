package com.iseonjwa.payment.payment.domain;

/**
 * 결제를 처리한 PG. 결제마다 하나로 정해져 이후 승인·재확인·환불·Ops 조회가 모두 이 PG로 간다(ADR 0023 2026-11-10 개정).
 *
 * <p>{@code MOCK_ALT}는 서버 쪽 대체 PG(모의)다. 기본 PG(MOCK)가 결제를 시작하지 못했다고 확정된 결제만 이 값으로 옮겨 간다
 * (payment.pg.failover). 클라이언트가 고를 수 있는 값이 아니고 서버 기본 PG로도 쓰지 않는다.
 */
public enum PgProvider { MOCK, TOSS, MOCK_ALT }
