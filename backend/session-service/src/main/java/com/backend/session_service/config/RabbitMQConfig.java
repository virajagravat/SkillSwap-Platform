package com.backend.session_service.config;

import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares the RabbitMQ exchange and JSON converter used to publish session completion events.
 */
@Configuration
public class RabbitMQConfig {

    public static final String SESSION_EVENTS_EXCHANGE = "skillswap.session.events";
    public static final String SESSION_COMPLETED_ROUTING_KEY = "session.completed";

    @Bean
    public DirectExchange sessionEventsExchange() {
        return new DirectExchange(SESSION_EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public MessageConverter rabbitMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
