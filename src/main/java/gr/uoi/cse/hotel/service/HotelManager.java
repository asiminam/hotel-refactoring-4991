package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.dto.*;
import gr.uoi.cse.hotel.model.*;
import gr.uoi.cse.hotel.repository.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Intentionally oversized application service for a refactoring exercise. */
@Service
@Transactional
public class HotelManager {

	private final RoomRepository rooms;
	private final GuestRepository guests;
	private final ReservationRepository reservations;

	private final PaymentRepository payments;

	// replaced EventRepository and outbox with EventRecorder
	private final EventRecorder recorder;

	// added PricingCalculator
	private final PricingCalculator pricing = new PricingCalculator();
	// added ReservationValidator
	private final ReservationValidator reservationValidator = new ReservationValidator();
	// added GuestValidator
	private final GuestValidator guestValidator = new GuestValidator();
	//added GuestNotifier
	private final GuestNotifier notifier = new GuestNotifier();
	
	public HotelManager(RoomRepository r, GuestRepository g, ReservationRepository b, PaymentRepository p,
			EventRepository e) {
		rooms = r;
		guests = g;
		reservations = b;
		payments = p;
		// replaced event with recorder
		recorder = new EventRecorder(e);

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
			recordPaymentInternal(r, request.deposit(), request.paymentMethod(), "DEPOSIT-" + r.getCode(),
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

		// replaced the refund calculation with refundCancelledReservation
		BigDecimal refundAmount = refundCancelledReservation(r, fee, refund);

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

	public Reservation checkIn(Long id, CheckInRequest request) {

		Reservation r = getReservation(id);
		int actualAdults = request.actualAdults();
		int actualChildren = request.actualChildren();
		String documentNumber = request.documentNumber();
		boolean roomInspected = request.roomInspected();
		if (r.getStatus() != ReservationStatus.CONFIRMED)
			throw new IllegalStateException("Only confirmed reservations can check in");
		if (!LocalDate.now().equals(r.getCheckInDate()))
			throw new IllegalStateException("Check-in is allowed only on arrival date");
		if (actualAdults < 1 || actualAdults + actualChildren > r.getRoom().getCapacity())
			throw new IllegalArgumentException("Invalid guest count");
		if (documentNumber == null || documentNumber.trim().length() < 5)
			throw new IllegalArgumentException("Identity document is required");
		if (!roomInspected || !r.getRoom().isClean())
			throw new IllegalStateException("Room must be inspected and clean");

		r.setAdults(actualAdults);
		r.setChildren(actualChildren);
		r.getGuest().setDocumentNumber(documentNumber.trim());
		r.setStatus(ReservationStatus.CHECKED_IN);
		r.setActualCheckIn(LocalDateTime.now());
		r.setUpdatedAt(LocalDateTime.now());
		r.getRoom().setClean(false);
		reservations.save(r);
		guests.save(r.getGuest());
		rooms.save(r.getRoom());

		// replaced event.save with recorder.record
		recorder.record("RESERVATION", id, "CHECKED_IN", request.actor(),
				"guests=" + (actualAdults + actualChildren) + ", notes=" + clean(request.notes()));

		if (request.sendWelcome())
			// replaced outbox.add with notifier.send
			notifier.send(r.getGuest().getEmail(), "Welcome", "Welcome to our hotel. Room " + r.getRoom().getNumber());

		return r;

	}

	public Reservation checkOut(Long id, CheckOutRequest request) {

		Reservation r = getReservation(id);
		BigDecimal minibar = request.minibar();
		BigDecimal damages = request.damages();
		BigDecimal lateFee = request.lateFee();
		if (r.getStatus() != ReservationStatus.CHECKED_IN)
			throw new IllegalStateException("Only checked-in reservations can check out");
		if (minibar == null || minibar.signum() < 0 || damages == null || damages.signum() < 0 || lateFee == null
				|| lateFee.signum() < 0)
			throw new IllegalArgumentException("Charges cannot be negative");
		BigDecimal charges = minibar.add(damages).add(lateFee);
		r.setTotalAmount(r.getTotalAmount().add(charges));
		BigDecimal balance = r.getTotalAmount().subtract(r.getPaidAmount());
		if (balance.signum() > 0)
			recordPaymentInternal(r, balance, request.paymentMethod(), request.paymentReference(),
					request.actor());
		r.setStatus(ReservationStatus.CHECKED_OUT);
		r.setActualCheckOut(LocalDateTime.now());
		r.setUpdatedAt(LocalDateTime.now());
		r.getRoom().setClean(false);
		r.getGuest().setStays(r.getGuest().getStays() + 1);
		r.getGuest().setLoyaltyPoints(r.getGuest().getLoyaltyPoints() + r.getTotalAmount().intValue() / 10);
		reservations.save(r);
		rooms.save(r.getRoom());
		guests.save(r.getGuest());

		// replaced event.save with recorder.record
		recorder.record("RESERVATION", id, "CHECKED_OUT", request.actor(),
				"extra charges=" + charges + ", total=" + r.getTotalAmount());

		if (request.emailInvoice())
			// replaced outbox.add with notifier.send
			notifier.send(r.getGuest().getEmail(), "Invoice " + r.getCode(),
					"Total EUR " + r.getTotalAmount() + ", paid EUR " + r.getPaidAmount());

		return r;

	}

	public Payment recordPayment(Long id, BigDecimal amount, String method, String reference, String actor,
			boolean sendReceipt) {
		Reservation r = getReservation(id);
		Payment p = recordPaymentInternal(r, amount, method, reference, actor);
		if (sendReceipt)
			// replaced outbox.add with notifier.send
			notifier.send(r.getGuest().getEmail(), "Payment receipt",
					"Received EUR " + amount + " for " + r.getCode());
		return p;

	}

	private Payment recordPaymentInternal(Reservation r, BigDecimal amount, String method, String reference,
			String actor) {
		if (amount == null || amount.signum() <= 0)
			throw new IllegalArgumentException("Payment amount must be positive");
		if (method == null || !List.of("CASH", "CARD", "BANK_TRANSFER").contains(method))
			throw new IllegalArgumentException("Invalid payment method");
		if (reference == null || reference.isBlank())
			throw new IllegalArgumentException("Payment reference is required");
		Payment p = payments.save(new Payment(r, amount, method, reference.trim(), LocalDateTime.now(), false));
		r.setPaidAmount(r.getPaidAmount().add(amount));
		r.setPaymentStatus(r.getPaidAmount().compareTo(r.getTotalAmount()) >= 0 ? PaymentStatus.PAID
				: PaymentStatus.PARTIALLY_PAID);
		if (r.getStatus() == ReservationStatus.PENDING)
			r.setStatus(ReservationStatus.CONFIRMED);
		reservations.save(r);

		// replaced event.save with recorder.record
		recorder.record("PAYMENT", p.getId(), "RECEIVED", actor,
				"reservation=" + r.getCode() + ", amount=" + amount);

		return p;

	}

	// replaced guest-related parameters with the GuestDetails object
	public Guest createGuest(GuestDetails details, String actor, boolean sendWelcome) {

		// replaced the if statements with GuestValidator and kept the original email check order
		boolean emailAlreadyRegistered = details.email() != null
				&& guests.findByEmailIgnoreCase(details.email().trim()).isPresent();
		List<String> errors = guestValidator.validate(details, emailAlreadyRegistered);
		// replaced the if statement with throwIfInvalid
		throwIfInvalid(errors);

		// replaced the copied field assignments with applyGuestDetails
		Guest g = new Guest();
		applyGuestDetails(g, details);
		g = guests.save(g);

		// replaced event.save with recorder.record
		recorder.record("GUEST", g.getId(), "CREATED", actor, "email=" + g.getEmail() + ", vip=" + details.vip());

		if (sendWelcome)
			// replaced outbox.add with notifier.send
			notifier.send(g.getEmail(), "Welcome", "Welcome " + g.getFirstName());

		return g;

	}

	// replaced guest-related parameters with the GuestDetails object
	public Guest updateGuest(Long id, GuestDetails details, String actor, boolean sendNotice) {
		Guest g = getGuest(id);

		// replaced the if statements with GuestValidator and kept the original email check order
		Optional<Guest> old = details.email() == null ? Optional.empty()
				: guests.findByEmailIgnoreCase(details.email().trim());
		boolean emailAlreadyRegistered = old.isPresent() && !old.get().getId().equals(id);
		List<String> errors = guestValidator.validate(details, emailAlreadyRegistered);
		// replaced the if statement with throwIfInvalid
		throwIfInvalid(errors);

		String changes = g.getEmail() + "->" + details.email();
		// replaced the copied field assignments with applyGuestDetails
		applyGuestDetails(g, details);
		guests.save(g);

		// replaced event.save with recorder.record
		recorder.record("GUEST", id, "UPDATED", actor, changes);

		if (sendNotice)
			// replaced outbox.add with notifier.send
			notifier.send(g.getEmail(), "Profile updated", "Your guest profile was updated");

		return g;

	}

	public String managementReport(LocalDate from, LocalDate to, boolean includeCancelled, boolean details,
			String format) {
		if (from == null || to == null || to.isBefore(from))
			throw new IllegalArgumentException("Invalid report dates");
		List<Reservation> list = reservations.findAllByOrderByCheckInDateDesc().stream()
				.filter(r -> !r.getCheckInDate().isBefore(from) && !r.getCheckInDate().isAfter(to))
				.filter(r -> includeCancelled || r.getStatus() != ReservationStatus.CANCELLED).toList();
		BigDecimal revenue = list.stream().filter(r -> r.getStatus() != ReservationStatus.CANCELLED)
				.map(Reservation::getTotalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
		long nights = list.stream().mapToLong(
				r -> Duration.between(r.getCheckInDate().atStartOfDay(), r.getCheckOutDate().atStartOfDay()).toDays())
				.sum();
		StringBuilder b = new StringBuilder();
		if ("CSV".equalsIgnoreCase(format)) {
			b.append("code,guest,room,arrival,status,total\n");
			for (Reservation r : list)
				b.append(r.getCode()).append(',').append(r.getGuest().getFullName()).append(',')
						.append(r.getRoom().getNumber()).append(',').append(r.getCheckInDate()).append(',')
						.append(r.getStatus()).append(',').append(r.getTotalAmount()).append('\n');

		} else {
			b.append("HOTEL MANAGEMENT REPORT\nPeriod: ").append(from).append(" - ").append(to)
					.append("\nReservations: ").append(list.size()).append("\nRoom nights: ").append(nights)
					.append("\nRevenue: EUR ").append(revenue).append('\n');
			if (details)
				for (Reservation r : list)
					b.append(r.getCode()).append(" | ").append(r.getGuest().getFullName()).append(" | room ")
							.append(r.getRoom().getNumber()).append(" | ").append(r.getStatus()).append(" | EUR ")
							.append(r.getTotalAmount()).append('\n');

		}
		
		// replaced event.save with recorder.record
		recorder.record("REPORT", null, "GENERATED", "manager",
				"period=" + from + "/" + to + ", rows=" + list.size());

		return b.toString();

	}

	public void markRoomClean(Long id, boolean inspected, String employee) {
		Room r = rooms.findById(id).orElseThrow(() -> new IllegalArgumentException("Room not found"));
		if (!inspected)
			throw new IllegalArgumentException("Room inspection is required");
		r.setClean(true);
		rooms.save(r);

		// replaced event.save with recorder.record
		recorder.record("ROOM", id, "CLEANED", employee, "room=" + r.getNumber());

	}

	public Reservation getReservation(Long id) {
		return reservations.findById(id).orElseThrow(() -> new IllegalArgumentException("Reservation not found"));

	}

	public Guest getGuest(Long id) {
		return guests.findById(id).orElseThrow(() -> new IllegalArgumentException("Guest not found"));

	}

	public List<Room> allRooms() {
		return rooms.findAll();

	}

	public List<Room> activeRooms() {
		return rooms.findByActiveTrueOrderByNumber();

	}

	public List<Guest> allGuests() {
		return guests.findAllByOrderByLastNameAscFirstNameAsc();

	}

	public List<Reservation> allReservations() {
		return reservations.findAllByOrderByCheckInDateDesc();

	}

	public List<Payment> payments(Long id) {
		return payments.findByReservationIdOrderByPaidAt(id);

	}

	public List<HotelEvent> events() {
		// replaced events.findTop100ByOrderByOccurredAtDesc with recorder.getRecentEvents
		return recorder.recent();

	}

	public List<String> outbox() {
		// replaced outbox with notifier.messages
		return notifier.messages();

	}

	public void clearOutbox() {
		// replaced outbox.clear with notifier.clear
		notifier.clear();

	}

	private String clean(String s) {
		return s == null || s.isBlank() ? null : s.trim();

	}

	private void applyGuestDetails(Guest g, GuestDetails details) {
		g.setFirstName(details.firstName().trim());
		g.setLastName(details.lastName().trim());
		g.setEmail(details.email().trim().toLowerCase());
		g.setPhone(clean(details.phone()));
		g.setCountry(details.country().trim());
		g.setDocumentNumber(clean(details.documentNumber()));
		g.setVip(details.vip());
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

	private BigDecimal refundCancelledReservation(Reservation r, BigDecimal fee, boolean refund) {
		BigDecimal refundAmount = r.getPaidAmount().subtract(fee).max(BigDecimal.ZERO);
		if (refund && refundAmount.compareTo(BigDecimal.ZERO) > 0) {
			payments.save(new Payment(r, refundAmount.negate(), "REFUND", "CANCEL-" + r.getCode(), LocalDateTime.now(),
					true));
			r.setPaidAmount(r.getPaidAmount().subtract(refundAmount));
			r.setPaymentStatus(PaymentStatus.REFUNDED);
		}
		return refundAmount;
	}

}
