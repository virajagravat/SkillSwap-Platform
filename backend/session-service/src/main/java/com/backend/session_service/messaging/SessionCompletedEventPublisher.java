package com.backend.session_service.messaging;

import com.backend.session_service.config.RabbitMQConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Publishes SessionCompletedEvent to RabbitMQ only after the database transaction commits.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SessionCompletedEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSessionCompleted(SessionCompletedEvent event) {
        try {
            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.SESSION_EVENTS_EXCHANGE,
                    RabbitMQConfig.SESSION_COMPLETED_ROUTING_KEY,
                    event);
            log.info("Published SessionCompletedEvent eventId={} exchangeId={}",
                    event.getEventId(), event.getExchangeId());
        } catch (Exception ex) {
            log.error("Failed to publish SessionCompletedEvent eventId={} exchangeId={}: {}",
                    event.getEventId(), event.getExchangeId(), ex.getMessage(), ex);
        }
    }
}
