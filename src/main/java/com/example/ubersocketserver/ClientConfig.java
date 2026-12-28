package com.example.ubersocketserver;

import com.example.contracts.ServiceNames;
import com.example.websupport.ServiceClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class ClientConfig {

    @Bean
    BookingClient bookingClient(ServiceClients clients) {
        return clients.create(BookingClient.class, ServiceNames.BOOKING);
    }
}
