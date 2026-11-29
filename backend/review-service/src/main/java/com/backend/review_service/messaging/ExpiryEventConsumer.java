package com.backend.review_service.messaging;

import com.backend.review_service.config.RabbitMQConfig;
import com.backend.review_service.repository.ReviewRepository;
import com.backend.review_service.service.ReviewExpiryService;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Consumes exchange expiry messages from RabbitMQ and applies manual ACK only after DB commit.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExpiryEventConsumer {

    private final ReviewExpiryService reviewExpiryService;
    private final ReviewRepository reviewRepository;
    private final RabbitTemplate rabbitTemplate;
    private final ConsumerRetryHelper retryHelper;

    @RabbitListener(queues = RabbitMQConfig.REVIEW_EXPIRY_QUEUE)
    public void onExpiryEvent(
            ExpiryEventPayload payload,
            Message message,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            boolean processed = reviewExpiryService.processExpiryEvent(payload);
            if (!processed) {
                requeueUntilDeadline(payload);
            }
            channel.basicAck(deliveryTag, false);
        } catch (Exception ex) {
            retryHelper.handleFailure(
                    message,
                    channel,
                    deliveryTag,
                    RabbitMQConfig.REVIEW_EXPIRY_RETRY_10S_QUEUE,
                    RabbitMQConfig.REVIEW_EXPIRY_RETRY_30S_QUEUE,
                    RabbitMQConfig.REVIEW_EXPIRY_DLQ_ROUTING_KEY,
                    ex);
        }
    }

    private void requeueUntilDeadline(ExpiryEventPayload payload) {
        Instant dbNow = reviewRepository.currentDatabaseTimestamp();
        long remainingMs = payload.getDeadlineAt() != null && payload.getDeadlineAt().isAfter(dbNow)
                ? Math.max(1000L, Duration.between(dbNow, payload.getDeadlineAt()).toMillis())
                : 60_000L;
        MessagePostProcessor postProcessor = msg -> {
            msg.getMessageProperties().setExpiration(String.valueOf(remainingMs));
            return msg;
        };
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.REVIEW_EXPIRY_EXCHANGE,
                RabbitMQConfig.REVIEW_EXPIRY_DELAY_ROUTING_KEY,
                payload,
                postProcessor);
    }
}
