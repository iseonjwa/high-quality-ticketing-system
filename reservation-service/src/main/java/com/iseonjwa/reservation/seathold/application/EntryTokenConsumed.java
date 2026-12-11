package com.iseonjwa.reservation.seathold.application;

/**
 * 좌석 선점에 입장 토큰을 썼다는 사실(ADR 0053, ISE-317). 대기열이 받아 그 토큰의 {@code issued} 기록을 지운다.
 *
 * <p>Note: 선점 트랜잭션이 끝나 커넥션을 돌려준 뒤에 발행한다. 받는 쪽은 {@code @EventListener}라 발행한 스레드에서 바로 돌므로,
 * 트랜잭션 안에서 발행하면 대기열 Redis를 기다리는 동안 커넥션을 쥔다. {@code AFTER_COMMIT} 리스너도 커넥션 반납 전에 돈다.
 */
public record EntryTokenConsumed(long scheduleId, long userId, String entryTokenJti) {
}
