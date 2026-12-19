package gr.uoi.cse.hotel.dto;

import java.math.BigDecimal;
import java.time.LocalDate;


public record ReservationRequest(
		Long guestId,
		Long roomId,
		LocalDate checkIn,
		LocalDate checkOut,
		int adults,
		int children,
		boolean breakfast,
		boolean parking,
		boolean airportTransfer,
		String specialRequests,
		String source,
		String promoCode,
		BigDecimal deposit,
		String paymentMethod,
		String actor,
		boolean sendConfirmation) {
}
