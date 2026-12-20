package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.dto.ReservationRequest;
import gr.uoi.cse.hotel.dto.ReservationUpdateRequest;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

// Service that validates reservation requests before creation or update
public class ReservationValidator {

	private static final List<String> SOURCES = List.of("DIRECT", "PHONE", "BOOKING_SITE", "AGENCY");

	public List<String> validate(ReservationRequest request) {
		return validate(new ReservationDetails(request.roomId(), request.checkIn(), request.checkOut(),
				request.adults(), request.children(), request.specialRequests(), request.source()), request.guestId(),
				true);
	}

	public List<String> validate(ReservationUpdateRequest request) {
		return validate(new ReservationDetails(request.roomId(), request.checkIn(), request.checkOut(),
				request.adults(), request.children(), request.specialRequests(), request.source()), null, false);
	}

	private List<String> validate(ReservationDetails details, Long guestId, boolean requireGuest) {
		List<String> errors = new ArrayList<>();

		if (requireGuest && guestId == null)
			errors.add("Guest is required");
		if (details.roomId() == null)
			errors.add("Room is required");

		if (details.checkIn() == null)
			errors.add("Check-in date is required");
		if (details.checkOut() == null)
			errors.add("Check-out date is required");

		if (details.checkIn() != null && details.checkOut() != null
				&& !details.checkOut().isAfter(details.checkIn()))
			errors.add("Check-out must be after check-in");

		if (details.checkIn() != null && details.checkIn().isBefore(LocalDate.now()))
			errors.add("Check-in cannot be in the past");

		if (details.adults() < 1)
			errors.add("At least one adult is required");
		if (details.children() < 0)
			errors.add("Children cannot be negative");

		if (details.specialRequests() != null && details.specialRequests().length() > 1000)
			errors.add("Special requests must not exceed 1000 characters");

		if (details.source() == null || !SOURCES.contains(details.source()))
			errors.add("A valid source is required");

		return errors;
	}

	private record ReservationDetails(
			Long roomId,
			LocalDate checkIn,
			LocalDate checkOut,
			int adults,
			int children,
			String specialRequests,
			String source) {
	}
}
