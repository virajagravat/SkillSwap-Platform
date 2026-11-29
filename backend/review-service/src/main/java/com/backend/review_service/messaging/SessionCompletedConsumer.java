package com.backend.review_service.messaging;

import com.backend.review_service.config.RabbitMQConfig;
import com.backend.review_service.service.SessionCompletionService;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Consumes session completion events from RabbitMQ with manual ACK after DB commit.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SessionCompletedConsumer {

    private final SessionCompletionService sessionCompletionService;
    private final ConsumerRetryHelper retryHelper;

    @RabbitListener(queues = RabbitMQConfig.SESSION_COMPLETED_QUEUE)
    public void onSessionCompleted(
            SessionCompletedEvent event,
            Message message,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            sessionCompletionService.processSessionCompleted(event);
            channel.basicAck(deliveryTag, false);
        } catch (Exception ex) {
            retryHelper.handleFailure(
                    message,
                    channel,
                    deliveryTag,
                    RabbitMQConfig.SESSION_COMPLETED_RETRY_10S_QUEUE,
                    RabbitMQConfig.SESSION_COMPLETED_RETRY_30S_QUEUE,
                    RabbitMQConfig.SESSION_COMPLETED_DLQ_ROUTING_KEY,
                    ex);
        }
    }
}
