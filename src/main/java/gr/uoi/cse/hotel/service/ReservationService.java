package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.dto.*;
import gr.uoi.cse.hotel.model.*;
import gr.uoi.cse.hotel.repository.*;

import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

// Service that manages reservation operations
public class ReservationService {

	private final RoomRepository rooms;
	private final GuestRepository guests;
	private final ReservationRepository reservations;
	private final PricingCalculator pricing;
	private final ReservationValidator reservationValidator;
	private final EventRecorder recorder;
	private final GuestNotifier notifier;
	private final PaymentService payments;

	public ReservationService(RoomRepository rooms, GuestRepository guests, ReservationRepository reservations,
			PricingCalculator pricing, ReservationValidator reservationValidator, EventRecorder recorder,
			GuestNotifier notifier, PaymentService payments) {
		this.rooms = rooms;
		this.guests = guests;
		this.reservations = reservations;
		this.pricing = pricing;
		this.reservationValidator = reservationValidator;
		this.recorder = recorder;
		this.notifier = notifier;
		this.payments = payments;
	}

	public List<Reservation> searchReservations(String query, String status, LocalDate from, LocalDate to,
			String source, boolean unpaidOnly) {

		List<Reservation> result = new ArrayList<>(reservations.findAllByOrderByCheckInDateDesc());

		if (query != null && !query.isBlank()) {
			String q = query.trim().toLowerCase();
			result = result.stream()
					.filter(x -> x.getCode().toLowerCase().contains(q)
							|| x.getGuest().getFullName().toLowerCase().contains(q)
							|| x.getGuest().getEmail().toLowerCase().contains(q)
							|| x.getRoom().getNumber().toLowerCase().contains(q))
					.toList();

		}

		if (status != null && !status.isBlank() && !status.equals("ALL")) {
			ReservationStatus s = ReservationStatus.valueOf(status);
			result = result.stream().filter(x -> x.getStatus() == s).toList();

		}

		if (from != null)
			result = result.stream().filter(x -> !x.getCheckOutDate().isBefore(from)).toList();

		if (to != null)
			result = result.stream().filter(x -> !x.getCheckInDate().isAfter(to)).toList();

		if (source != null && !source.isBlank() && !source.equals("ALL"))
			result = result.stream().filter(x -> source.equalsIgnoreCase(x.getSource())).toList();

		if (unpaidOnly)
			result = result.stream().filter(
					x -> x.getPaymentStatus() != PaymentStatus.PAID && x.getStatus() != ReservationStatus.CANCELLED)
					.toList();

		return result;

	}

	// replaced all parameters with the PriceQuoteRequest object
	public BigDecimal quoteReservation(PriceQuoteRequest request) {

		if (request.roomId() == null)
			throw new IllegalArgumentException("Room is required");

		if (request.checkIn() == null || request.checkOut() == null || !request.checkOut().isAfter(request.checkIn()))
			throw new IllegalArgumentException("Check-out must be after check-in");

		Room room = rooms.findById(request.roomId()).orElseThrow(() -> new IllegalArgumentException("Room not found"));

		if (request.adults() < 1 || request.adults() + request.children() > room.getCapacity())
			throw new IllegalArgumentException("Guest count exceeds room capacity");

		// replaced the for loop with the PricingCalculator and a PricingRequest parameter object
		PriceBreakdown breakdown = pricing.calculate(new PricingRequest(room, request.checkIn(), request.checkOut(),
				request.adults(), request.children(), request.breakfast(), request.parking(), request.transfer(),
				request.promoCode(), request.vip()));

		return breakdown.totalAmount();
	}

	// replaced all parameters with the ReservationRequest object
	public Reservation createReservation(ReservationRequest request) {

		// replaced the long validator call with the ReservationRequest object
		List<String> errors = reservationValidator.validate(request);
		// replaced the if statement with throwIfInvalid
		throwIfInvalid(errors);

		Guest guest = guests.findById(request.guestId()).orElseThrow(() -> new IllegalArgumentException("Guest not found"));
		Room room = rooms.findById(request.roomId()).orElseThrow(() -> new IllegalArgumentException("Room not found"));

		// replaced the if statements with ensureRoomAvailable
		ensureRoomAvailable(room, request.adults(), request.children(), request.roomId(), request.checkIn(),
				request.checkOut(), null);

		// replaced the for loop with the PricingCalculator and a PricingRequest parameter object
		PriceBreakdown price = pricing.calculate(new PricingRequest(room, request.checkIn(), request.checkOut(),
				request.adults(), request.children(), request.breakfast(), request.parking(), request.airportTransfer(),
				request.promoCode(), guest.isVip()));

		// replaced the Reservation constructor with buildNewReservation
		Reservation r = buildNewReservation(request, guest, room, price);
		r = reservations.save(r);

		if (request.deposit() != null && request.deposit().compareTo(BigDecimal.ZERO) > 0)
			payments.recordPaymentInternal(r, request.deposit(), request.paymentMethod(), "DEPOSIT-" + r.getCode(),
					request.actor());

		// replaced event.save with recorder.record
		recorder.record("RESERVATION", r.getId(), "CREATED", request.actor(),
				"room=" + room.getNumber() + ", total=" + price.totalAmount());

		if (request.sendConfirmation())
			// replaced outbox.add with notifier.send
			notifier.send(guest.getEmail(), "Reservation " + r.getCode(),
					"Stay " + request.checkIn() + " to " + request.checkOut() + ", total EUR " + price.totalAmount());

		return r;

	}

	// replaced all parameters with the ReservationUpdateRequest object
	public Reservation updateReservation(ReservationUpdateRequest request) {

		Reservation r = getReservation(request.id());

		// replaced the long validator call with the ReservationUpdateRequest object
		List<String> errors = reservationValidator.validate(request);
		// replaced the if statement with throwIfInvalid
		throwIfInvalid(errors);

		// restored the original status check for edits
		if (r.getStatus() == ReservationStatus.CHECKED_OUT || r.getStatus() == ReservationStatus.CANCELLED)
			throw new IllegalStateException("Completed or cancelled reservation cannot be edited");

		Room room = rooms.findById(request.roomId()).orElseThrow(() -> new IllegalArgumentException("Room not found"));

		// replaced the if statements with ensureRoomAvailable
		ensureRoomAvailable(room, request.adults(), request.children(), request.roomId(), request.checkIn(),
				request.checkOut(), request.id());

		// replaced the for loop with the PricingCalculator and a PricingRequest parameter object
		PriceBreakdown price = pricing.calculate(new PricingRequest(room, request.checkIn(), request.checkOut(),
				request.adults(), request.children(), request.breakfast(), request.parking(), request.airportTransfer(),
				request.promoCode(), r.getGuest().isVip()));

		String changes = "room=" + r.getRoom().getNumber() + "->" + room.getNumber() + ", dates=" + r.getCheckInDate()
				+ "/" + r.getCheckOutDate() + "->" + request.checkIn() + "/" + request.checkOut() + ", total="
				+ r.getTotalAmount() + "->" + price.totalAmount();

		// replaced the Reservation setters with applyReservationChanges
		applyReservationChanges(r, request, room, price);

		// replaced event.save with recorder.record
		recorder.record("RESERVATION", request.id(), "UPDATED", request.actor(), changes);

		if (request.notifyGuest())
			// replaced outbox.add with notifier.send
			notifier.send(r.getGuest().getEmail(), "Reservation updated", changes);

		return r;

	}

	public Reservation cancelReservation(Long id, String reason, boolean waiveFee, boolean refund, String actor,
			boolean notifyGuest) {

		Reservation r = getReservation(id);

		// replaced the if statements with ensureCancellable
		ensureCancellable(r, reason);

		// replaced the cancellation fee calculation with cancellationFee
		BigDecimal fee = cancellationFee(r, waiveFee);

		// moved the refund calculation to PaymentService
		BigDecimal refundAmount = payments.refundCancelledReservation(r, fee, refund);

		r.setStatus(ReservationStatus.CANCELLED);
		r.setUpdatedAt(LocalDateTime.now());
		reservations.save(r);

		// replaced event.save with recorder.record
		recorder.record("RESERVATION", id, "CANCELLED", actor,
				"reason=" + reason.trim() + ", fee=" + fee + ", refund=" + refundAmount);

		if (notifyGuest)
			// replaced outbox.add with notifier.send
			notifier.send(r.getGuest().getEmail(), "Reservation cancelled",
					"Cancellation fee EUR " + fee + ", refund EUR " + refundAmount);

		return r;

	}

	public Reservation getReservation(Long id) {
		return reservations.findById(id).orElseThrow(() -> new IllegalArgumentException("Reservation not found"));

	}

	public List<Reservation> allReservations() {
		return reservations.findAllByOrderByCheckInDateDesc();

	}

	private String clean(String s) {
		return s == null || s.isBlank() ? null : s.trim();

	}

	// added throwIfInvalid method for ReservationValidator errors
	private void throwIfInvalid(List<String> errors) {
		if (!errors.isEmpty())
			throw new IllegalArgumentException(String.join("; ", errors));
	}

	private void ensureRoomAvailable(Room room, int adults, int children, Long roomId, LocalDate checkIn,
			LocalDate checkOut, Long excludedReservationId) {
		if (!room.isActive())
			throw new IllegalStateException("Inactive room cannot be reserved");
		if (adults + children > room.getCapacity())
			throw new IllegalArgumentException("Guest count exceeds room capacity");

		boolean overlaps;
		if (excludedReservationId == null) {
			overlaps = !reservations.overlapping(roomId, checkIn, checkOut).isEmpty();
		} else {
			overlaps = reservations.overlapping(roomId, checkIn, checkOut).stream()
					.anyMatch(x -> !x.getId().equals(excludedReservationId));
		}
		if (overlaps)
			throw new IllegalStateException("Room is not available for these dates");
	}

	private Reservation buildNewReservation(ReservationRequest request, Guest guest, Room room,
			PriceBreakdown price) {
		LocalDateTime now = LocalDateTime.now();
		Reservation r = new Reservation();
		r.setCode("RSV-" + now.format(DateTimeFormatter.ofPattern("yyMMddHHmmss")) + "-" + (reservations.count() + 1));
		r.setGuest(guest);
		r.setRoom(room);
		r.setCheckInDate(request.checkIn());
		r.setCheckOutDate(request.checkOut());
		r.setAdults(request.adults());
		r.setChildren(request.children());
		r.setBreakfast(request.breakfast());
		r.setParking(request.parking());
		r.setAirportTransfer(request.airportTransfer());
		r.setSpecialRequests(clean(request.specialRequests()));
		r.setSource(request.source());
		r.setRoomAmount(price.roomAmount());
		r.setExtrasAmount(price.extrasAmount());
		r.setDiscountAmount(price.discountAmount());
		r.setTotalAmount(price.totalAmount());
		r.setPaidAmount(BigDecimal.ZERO);
		r.setPaymentStatus(PaymentStatus.UNPAID);
		r.setStatus(request.deposit() != null && request.deposit().compareTo(BigDecimal.ZERO) > 0
				? ReservationStatus.CONFIRMED
				: ReservationStatus.PENDING);
		r.setCreatedAt(now);
		r.setUpdatedAt(now);
		return r;
	}

	private void applyReservationChanges(Reservation r, ReservationUpdateRequest request, Room room,
			PriceBreakdown price) {
		r.setRoom(room);
		r.setCheckInDate(request.checkIn());
		r.setCheckOutDate(request.checkOut());
		r.setAdults(request.adults());
		r.setChildren(request.children());
		r.setBreakfast(request.breakfast());
		r.setParking(request.parking());
		r.setAirportTransfer(request.airportTransfer());
		r.setSpecialRequests(clean(request.specialRequests()));
		r.setSource(request.source());
		r.setRoomAmount(price.roomAmount());
		r.setExtrasAmount(price.extrasAmount());
		r.setDiscountAmount(price.discountAmount());
		r.setTotalAmount(price.totalAmount());
		r.setUpdatedAt(LocalDateTime.now());
		reservations.save(r);
	}

	private void ensureCancellable(Reservation r, String reason) {
		if (r.getStatus() == ReservationStatus.CHECKED_IN || r.getStatus() == ReservationStatus.CHECKED_OUT)
			throw new IllegalStateException("Checked-in or completed stay cannot be cancelled");
		if (r.getStatus() == ReservationStatus.CANCELLED)
			throw new IllegalStateException("Reservation is already cancelled");
		if (reason == null || reason.trim().length() < 5)
			throw new IllegalArgumentException("Cancellation reason must have at least 5 characters");
	}

	private BigDecimal cancellationFee(Reservation r, boolean waiveFee) {
		BigDecimal fee = BigDecimal.ZERO;
		long days = Duration.between(LocalDate.now().atStartOfDay(), r.getCheckInDate().atStartOfDay()).toDays();
		if (!waiveFee) {
			if (days < 1)
				fee = r.getTotalAmount();
			else if (days < 3)
				fee = r.getTotalAmount().multiply(new BigDecimal("0.50"));
			else if (days < 7)
				fee = r.getRoomAmount().divide(
						new BigDecimal(Math.max(1,
								Duration.between(r.getCheckInDate().atStartOfDay(),
										r.getCheckOutDate().atStartOfDay()).toDays())),
						2, RoundingMode.HALF_UP);
		}
		return fee;
	}
}
