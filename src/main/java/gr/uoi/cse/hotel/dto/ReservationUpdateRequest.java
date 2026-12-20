package gr.uoi.cse.hotel.dto;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;

public record ReservationUpdateRequest(
		Long id,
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
		String actor,
		Boolean notifyGuest) {

	// added defaults for the values that used to come from controller @RequestParam defaults
	public ReservationUpdateRequest {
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
		if (actor == null)
			actor = "reception";
		if (notifyGuest == null)
			notifyGuest = true;
	}

	// added the path id to the request object bound from the edit form
	public ReservationUpdateRequest withId(Long id) {
		return new ReservationUpdateRequest(id, roomId, checkIn, checkOut, adults, children, breakfast, parking,
				airportTransfer, specialRequests, source, promoCode, actor, notifyGuest);
	}
}
