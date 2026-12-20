package gr.uoi.cse.hotel.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Owns the request validation rules for reservations. The same checks were
 * previously duplicated in {@code createReservation} and
 * {@code updateReservation}; this class gives the rules one home.
 */
public class ReservationValidator {

	private static final List<String> SOURCES = List.of("DIRECT", "PHONE", "BOOKING_SITE", "AGENCY");

	public List<String> validate(Long guestId, Long roomId, LocalDate checkIn, LocalDate checkOut, int adults,
			int children, String specialRequests, String source, boolean requireGuest) {
		List<String> errors = new ArrayList<>();

		if (requireGuest && guestId == null)
			errors.add("Guest is required");
		if (roomId == null)
			errors.add("Room is required");

		if (checkIn == null)
			errors.add("Check-in date is required");
		if (checkOut == null)
			errors.add("Check-out date is required");

		if (checkIn != null && checkOut != null && !checkOut.isAfter(checkIn))
			errors.add("Check-out must be after check-in");

		if (checkIn != null && checkIn.isBefore(LocalDate.now()))
			errors.add("Check-in cannot be in the past");

		if (adults < 1)
			errors.add("At least one adult is required");
		if (children < 0)
			errors.add("Children cannot be negative");

		if (specialRequests != null && specialRequests.length() > 1000)
			errors.add("Special requests must not exceed 1000 characters");

		if (source == null || !SOURCES.contains(source))
			errors.add("A valid source is required");

		return errors;
	}
}
