package com.iseonjwa.payment.pg.application;

/**
 * PG 결과를 알 수 없는 원인. 재확인 스케줄러와 지표가 원인별로 다르게 다룬다.
 */
public enum UnknownCause {
    // 응답 시간 안에 결과를 받지 못함
    TIMEOUT,
    // 연결이 끊기거나 응답을 받기 전에 닫힘
    CONNECTION_LOST,
    // PG 5xx 또는 해석할 수 없는 응답(금액·통화 누락 포함)
    PG_ERROR,
    // PG가 아직 처리 중이라고 응답함
    PROCESSING,
    // 연결을 맺지 못해 요청 바이트가 PG에 닿지 않았음이 확실함(연결 거부·연결 시간 초과). 대체 PG 전환을 켠 서버의 어댑터만
    // 이 값을 쓰고, 끈 서버는 지금처럼 CONNECTION_LOST로 둔다. 결과는 여전히 모름으로 다뤄 거절로 닫지 않는다
    NOT_SENT,
    // 요청 형식·인증을 거절한 4xx. 우리 쪽 설정·코드 문제라 거절이 아니고 알림 대상이다
    CLIENT_ERROR
}
