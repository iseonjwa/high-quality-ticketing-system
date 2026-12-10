package com.iseonjwa.reservation.queue.application;

import com.iseonjwa.reservation.seathold.application.EntryTokenConsumed;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 선점에 쓴 입장 토큰을 대기열 {@code issued}에서 지워, 사용자가 바로 다시 줄을 설 수 있게 한다(ADR 0053, ISE-207·ISE-317).
 * 지우지 않으면 대기열이 이미 쓴 토큰을 최대 10분 동안 다시 내준다.
 *
 * <p>Note: 발행한 스레드에서 바로 돈다. 선점 쪽이 트랜잭션이 끝난 뒤 발행하므로 커넥션을 쥐지 않는다.
 * 실행 시점을 바꾸려면 {@link EntryTokenConsumed}의 주의점을 먼저 본다.
 */
@Slf4j
@Component
public class ConsumedEntryTokenListener {
    private final QueueService queue;

    public ConsumedEntryTokenListener(QueueService queue) {
        this.queue = queue;
    }

    /**
     * 대기열의 현재 기록이 이 jti일 때만 지운다. 다른 토큰이거나 이미 없으면 아무것도 하지 않아 여러 번 받아도 된다.
     * 선점은 이미 끝났으므로 정리에 실패해도 응답을 바꾸지 않는다. 실패하면 같은 토큰의 다음 선점을 거절할 때 다시 받는다.
     */
    @EventListener
    public void on(EntryTokenConsumed event) {
        try {
            queue.discardEntryToken(event.scheduleId(), event.userId(), event.entryTokenJti());
        } catch (RuntimeException exception) {
            // Redis 장애·차단기 열림(QueueStorageUnavailableException)을 포함한다. 잡지 않으면 발행한 쪽으로 던져져
            // 커밋된 선점이 500으로 나간다
            log.warn("입장 토큰 대기열 정리 실패 scheduleId={} userId={}", event.scheduleId(), event.userId(), exception);
        }
    }
}
