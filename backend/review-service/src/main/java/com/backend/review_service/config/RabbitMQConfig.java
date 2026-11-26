package com.backend.review_service.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares RabbitMQ exchanges, queues, bounded retry queues (10s, 30s), and DLQs.
 */
@Configuration
public class RabbitMQConfig {

    public static final String SESSION_EVENTS_EXCHANGE = "skillswap.session.events";
    public static final String SESSION_COMPLETED_ROUTING_KEY = "session.completed";
    public static final String SESSION_COMPLETED_QUEUE = "review.session.completed.queue";
    public static final String SESSION_COMPLETED_RETRY_10S_QUEUE = "review.session.completed.retry.10s.queue";
    public static final String SESSION_COMPLETED_RETRY_30S_QUEUE = "review.session.completed.retry.30s.queue";
    public static final String SESSION_COMPLETED_DLQ = "review.session.completed.dlq";
    public static final String SESSION_COMPLETED_DLQ_ROUTING_KEY = "session.completed.dlq";

    public static final String REVIEW_EXPIRY_EXCHANGE = "skillswap.review.expiry.events";
    public static final String REVIEW_EXPIRY_DELAY_ROUTING_KEY = "review.expiry.delay";
    public static final String REVIEW_EXPIRY_DUE_ROUTING_KEY = "review.expiry.due";
    public static final String REVIEW_EXPIRY_DELAY_QUEUE = "review.expiry.delay.queue";
    public static final String REVIEW_EXPIRY_QUEUE = "review.expiry.queue";
    public static final String REVIEW_EXPIRY_RETRY_10S_QUEUE = "review.expiry.retry.10s.queue";
    public static final String REVIEW_EXPIRY_RETRY_30S_QUEUE = "review.expiry.retry.30s.queue";
    public static final String REVIEW_EXPIRY_DLQ = "review.expiry.dlq";
    public static final String REVIEW_EXPIRY_DLQ_ROUTING_KEY = "review.expiry.dlq";

    public static final String REVIEW_DLX_EXCHANGE = "skillswap.review.dlx";

    @Bean
    public MessageConverter rabbitMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    @Bean
    public DirectExchange sessionEventsExchange() {
        return new DirectExchange(SESSION_EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange reviewExpiryExchange() {
        return new DirectExchange(REVIEW_EXPIRY_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange reviewDlxExchange() {
        return new DirectExchange(REVIEW_DLX_EXCHANGE, true, false);
    }

    // --- Session Completed Queues ---

    @Bean
    public Queue sessionCompletedQueue() {
        return QueueBuilder.durable(SESSION_COMPLETED_QUEUE).build();
    }

    @Bean
    public Binding sessionCompletedBinding() {
        return BindingBuilder.bind(sessionCompletedQueue())
                .to(sessionEventsExchange())
                .with(SESSION_COMPLETED_ROUTING_KEY);
    }

    @Bean
    public Queue sessionCompletedRetry10sQueue() {
        return QueueBuilder.durable(SESSION_COMPLETED_RETRY_10S_QUEUE)
                .ttl(10_000)
                .deadLetterExchange(SESSION_EVENTS_EXCHANGE)
                .deadLetterRoutingKey(SESSION_COMPLETED_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue sessionCompletedRetry30sQueue() {
        return QueueBuilder.durable(SESSION_COMPLETED_RETRY_30S_QUEUE)
                .ttl(30_000)
                .deadLetterExchange(SESSION_EVENTS_EXCHANGE)
                .deadLetterRoutingKey(SESSION_COMPLETED_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue sessionCompletedDlq() {
        return QueueBuilder.durable(SESSION_COMPLETED_DLQ).build();
    }

    @Bean
    public Binding sessionCompletedDlqBinding() {
        return BindingBuilder.bind(sessionCompletedDlq())
                .to(reviewDlxExchange())
                .with(SESSION_COMPLETED_DLQ_ROUTING_KEY);
    }

    // --- Review Expiry Queues (TTL+DLX delay queue + bounded retry + DLQ) ---

    @Bean
    public Queue reviewExpiryDelayQueue() {
        return QueueBuilder.durable(REVIEW_EXPIRY_DELAY_QUEUE)
                .deadLetterExchange(REVIEW_EXPIRY_EXCHANGE)
                .deadLetterRoutingKey(REVIEW_EXPIRY_DUE_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding reviewExpiryDelayBinding() {
        return BindingBuilder.bind(reviewExpiryDelayQueue())
                .to(reviewExpiryExchange())
                .with(REVIEW_EXPIRY_DELAY_ROUTING_KEY);
    }

    @Bean
    public Queue reviewExpiryQueue() {
        return QueueBuilder.durable(REVIEW_EXPIRY_QUEUE).build();
    }

    @Bean
    public Binding reviewExpiryBinding() {
        return BindingBuilder.bind(reviewExpiryQueue())
                .to(reviewExpiryExchange())
                .with(REVIEW_EXPIRY_DUE_ROUTING_KEY);
    }

    @Bean
    public Queue reviewExpiryRetry10sQueue() {
        return QueueBuilder.durable(REVIEW_EXPIRY_RETRY_10S_QUEUE)
                .ttl(10_000)
                .deadLetterExchange(REVIEW_EXPIRY_EXCHANGE)
                .deadLetterRoutingKey(REVIEW_EXPIRY_DUE_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue reviewExpiryRetry30sQueue() {
        return QueueBuilder.durable(REVIEW_EXPIRY_RETRY_30S_QUEUE)
                .ttl(30_000)
                .deadLetterExchange(REVIEW_EXPIRY_EXCHANGE)
                .deadLetterRoutingKey(REVIEW_EXPIRY_DUE_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue reviewExpiryDlq() {
        return QueueBuilder.durable(REVIEW_EXPIRY_DLQ).build();
    }

    @Bean
    public Binding reviewExpiryDlqBinding() {
        return BindingBuilder.bind(reviewExpiryDlq())
                .to(reviewDlxExchange())
                .with(REVIEW_EXPIRY_DLQ_ROUTING_KEY);
    }
}
