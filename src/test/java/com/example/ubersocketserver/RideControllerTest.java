package com.example.ubersocketserver;

import com.example.contracts.AssignDriverRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.client.HttpClientErrorException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RideControllerTest {

    private final BookingClient bookingClient = mock();
    private final KafkaTemplate<String, String> kafka = mock();
    private final RideController controller = new RideController(mock(SimpMessagingTemplate.class), bookingClient, kafka);

    @Test
    void acceptingAssignsTheDriver() {
        controller.rideResponse(() -> "3", new RideResponse(true, 9L));
        verify(bookingClient).assignDriver(9L, new AssignDriverRequest(3L));
    }

    @Test
    void decliningDoesNotAssignTheDriver() {
        controller.rideResponse(() -> "3", new RideResponse(false, 9L));
        controller.rideResponse(() -> "3", new RideResponse(null, 9L));
        verifyNoInteractions(bookingClient);
    }

    @Test
    void losingTheRaceIsNotAnError() {
        when(bookingClient.assignDriver(any(), any())).thenThrow(new HttpClientErrorException(HttpStatus.CONFLICT));
        assertThatCode(() -> controller.rideResponse(() -> "3", new RideResponse(true, 9L))).doesNotThrowAnyException();
        verifyNoInteractions(kafka);
    }
}
