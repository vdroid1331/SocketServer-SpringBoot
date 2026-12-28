package com.example.ubersocketserver;

import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;

/** Shows that Kafka works. Plan task 2.1 replaces it with real ride events. */
@Configuration
public class SampleTopic {

    static final String NAME = "sample-topic";
    private static final Logger log = LoggerFactory.getLogger(SampleTopic.class);

    @Bean
    NewTopic sampleKafkaTopic() {
        return new NewTopic(NAME, 1, (short) 1);
    }

    @KafkaListener(topics = NAME)
    void listen(String message) {
        log.info("Socket server received from Kafka: {}", message);
    }
}
