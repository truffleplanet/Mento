package com.mento.domain.payment.event;

public record PaymentApprovedEvent(
	Long paymentId,
	Long reservationId,
	Long userId
) {
}
