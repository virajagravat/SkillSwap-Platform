package com.backend.review_service.messaging;

import com.backend.review_service.config.RabbitMQConfig;
import com.backend.review_service.exception.NonRetryableEventException;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * Shared manual-ACK retry (3 max attempts: 10s, 30s) and DLQ routing helper for consumers.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConsumerRetryHelper {

    public static final String RETRY_COUNT_HEADER = "x-retry-count";
    public static final String FAILURE_REASON_HEADER = "x-failure-reason";
    public static final int MAX_ATTEMPTS = 3;

    private final RabbitTemplate rabbitTemplate;

    public void handleFailure(
            Message message,
            Channel channel,
            long deliveryTag,
            String retry10sQueue,
            String retry30sQueue,
            String dlqRoutingKey,
            Exception ex) throws IOException {
        int currentRetryCount = readRetryCount(message);
        int attemptNumber = currentRetryCount + 1;
        String reason = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();

        if (ex instanceof NonRetryableEventException || attemptNumber >= MAX_ATTEMPTS) {
            log.error("Routing message to DLQ (routingKey={}, attempt={}, nonRetryable={}): {}",
                    dlqRoutingKey, attemptNumber, ex instanceof NonRetryableEventException, reason);
            Message dlqMessage = copyWithHeaders(message, currentRetryCount, reason);
            rabbitTemplate.send(RabbitMQConfig.REVIEW_DLX_EXCHANGE, dlqRoutingKey, dlqMessage);
            channel.basicAck(deliveryTag, false);
            return;
        }

        int nextRetryCount = currentRetryCount + 1;
        String targetQueue = nextRetryCount == 1 ? retry10sQueue : retry30sQueue;
        log.warn("Scheduling consumer retry {} of {} via queue={}: {}",
                nextRetryCount, MAX_ATTEMPTS - 1, targetQueue, reason);
        Message retryMessage = copyWithHeaders(message, nextRetryCount, reason);
        rabbitTemplate.send("", targetQueue, retryMessage);
        channel.basicAck(deliveryTag, false);
    }

    private int readRetryCount(Message message) {
        Object header = message.getMessageProperties().getHeaders().get(RETRY_COUNT_HEADER);
        if (header instanceof Number number) {
            return number.intValue();
        }
        return 0;
    }

    private Message copyWithHeaders(Message original, int retryCount, String reason) {
        return MessageBuilder.withBody(original.getBody())
                .copyProperties(original.getMessageProperties())
                .setHeader(RETRY_COUNT_HEADER, retryCount)
                .setHeader(FAILURE_REASON_HEADER, reason.length() > 300 ? reason.substring(0, 300) : reason)
                .build();
    }
}
