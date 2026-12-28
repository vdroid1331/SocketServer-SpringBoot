package com.example.ubersocketserver;

import com.example.contracts.AssignDriverRequest;
import com.example.contracts.BookingView;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.PutExchange;

public interface BookingClient {

    @PutExchange("/api/v1/booking/{id}/driver")
    BookingView assignDriver(@PathVariable Long id, @RequestBody AssignDriverRequest request);
}
