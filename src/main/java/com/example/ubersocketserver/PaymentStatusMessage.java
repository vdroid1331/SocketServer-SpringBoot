package com.example.ubersocketserver;

import com.example.contracts.CurrencyCode;
import com.example.contracts.PaymentStatus;

public record PaymentStatusMessage(Long bookingId, PaymentStatus status, long amountPaise, long refundedPaise, CurrencyCode currency) {
}
