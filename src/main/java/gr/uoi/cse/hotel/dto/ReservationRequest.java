package gr.uoi.cse.hotel.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;

public record ReservationRequest(
		Long guestId,
		Long roomId,
		@DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
		LocalDate checkIn,
		@DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
		LocalDate checkOut,
		Integer adults,
		Integer children,
		Boolean breakfast,
		Boolean parking,
		Boolean airportTransfer,
		String specialRequests,
		String source,
		String promoCode,
		BigDecimal deposit,
		String paymentMethod,
		String actor,
		Boolean sendConfirmation) {

	// added defaults for the values that used to come from controller @RequestParam defaults
	public ReservationRequest {
		if (adults == null)
			adults = 0;
		if (children == null)
			children = 0;
		if (breakfast == null)
			breakfast = false;
		if (parking == null)
			parking = false;
		if (airportTransfer == null)
			airportTransfer = false;
		if (deposit == null)
			deposit = BigDecimal.ZERO;
		if (paymentMethod == null)
			paymentMethod = "CARD";
		if (actor == null)
			actor = "reception";
		if (sendConfirmation == null)
			sendConfirmation = true;
	}
}
