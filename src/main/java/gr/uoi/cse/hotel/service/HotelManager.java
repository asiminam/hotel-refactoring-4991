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
import java.util.concurrent.CopyOnWriteArrayList;

/** Intentionally oversized application service for a refactoring exercise. */
@Service
@Transactional
public class HotelManager {

	private final RoomRepository rooms;
	private final GuestRepository guests;
	private final ReservationRepository reservations;

	private final PaymentRepository payments;
	private final EventRepository events;
	private final List<String> outbox = new CopyOnWriteArrayList<>();

	public HotelManager(RoomRepository r, GuestRepository g, ReservationRepository b, PaymentRepository p,
			EventRepository e) {
		rooms = r;
		guests = g;
		reservations = b;
		payments = p;
		events = e;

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

		long nights = Duration.between(request.checkIn().atStartOfDay(), request.checkOut().atStartOfDay()).toDays();
		BigDecimal roomAmount = BigDecimal.ZERO;

		for (int i = 0; i < nights; i++) {
			LocalDate day = request.checkIn().plusDays(i);
			BigDecimal rate = room.getBasePrice();
			int month = day.getMonthValue();
			if (month == 7 || month == 8)
				rate = rate.multiply(new BigDecimal("1.40"));
			else if (month == 6 || month == 9)
				rate = rate.multiply(new BigDecimal("1.20"));
			if (day.getDayOfWeek() == DayOfWeek.FRIDAY || day.getDayOfWeek() == DayOfWeek.SATURDAY)
				rate = rate.multiply(new BigDecimal("1.15"));
			roomAmount = roomAmount.add(rate);

		}

		BigDecimal extras = BigDecimal.ZERO;
		if (request.breakfast())
			extras = extras.add(new BigDecimal(12 * (request.adults() + request.children()) * nights));
		if (request.parking())
			extras = extras.add(new BigDecimal(8 * nights));
		if (request.transfer())
			extras = extras.add(new BigDecimal("45"));

		BigDecimal subtotal = roomAmount.add(extras);
		BigDecimal discount = BigDecimal.ZERO;
		if (request.vip())
			discount = discount.add(subtotal.multiply(new BigDecimal("0.10")));
		if ("SUMMER10".equalsIgnoreCase(request.promoCode()))
			discount = discount.add(roomAmount.multiply(new BigDecimal("0.10")));
		if (nights >= 7)
			discount = discount.add(roomAmount.multiply(new BigDecimal("0.07")));

		return subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);

	}

	// replaced all parameters with the ReservationRequest object
	public Reservation createReservation(ReservationRequest request) {

		List<String> errors = new ArrayList<>();

		if (request.guestId() == null)
			errors.add("Guest is required");
		if (request.roomId() == null)
			errors.add("Room is required");

		if (request.checkIn() == null)
			errors.add("Check-in date is required");
		if (request.checkOut() == null)
			errors.add("Check-out date is required");

		if (request.checkIn() != null && request.checkOut() != null && !request.checkOut().isAfter(request.checkIn()))
			errors.add("Check-out must be after check-in");

		if (request.checkIn() != null && request.checkIn().isBefore(LocalDate.now()))
			errors.add("Check-in cannot be in the past");

		if (request.adults() < 1)
			errors.add("At least one adult is required");
		if (request.children() < 0)
			errors.add("Children cannot be negative");

		if (request.specialRequests() != null && request.specialRequests().length() > 1000)
			errors.add("Special requests must not exceed 1000 characters");

		if (request.source() == null || !List.of("DIRECT", "PHONE", "BOOKING_SITE", "AGENCY").contains(request.source()))
			errors.add("A valid source is required");

		if (!errors.isEmpty())
			throw new IllegalArgumentException(String.join("; ", errors));

		Guest guest = guests.findById(request.guestId()).orElseThrow(() -> new IllegalArgumentException("Guest not found"));
		Room room = rooms.findById(request.roomId()).orElseThrow(() -> new IllegalArgumentException("Room not found"));

		if (!room.isActive())
			throw new IllegalStateException("Inactive room cannot be reserved");
		if (request.adults() + request.children() > room.getCapacity())
			throw new IllegalArgumentException("Guest count exceeds room capacity");

		if (!reservations.overlapping(request.roomId(), request.checkIn(), request.checkOut()).isEmpty())
			throw new IllegalStateException("Room is not available for these dates");

		long nights = Duration.between(request.checkIn().atStartOfDay(), request.checkOut().atStartOfDay()).toDays();
		BigDecimal roomAmount = BigDecimal.ZERO;

		for (int i = 0; i < nights; i++) {
			LocalDate day = request.checkIn().plusDays(i);
			BigDecimal rate = room.getBasePrice();
			int month = day.getMonthValue();
			if (month == 7 || month == 8)
				rate = rate.multiply(new BigDecimal("1.40"));
			else if (month == 6 || month == 9)
				rate = rate.multiply(new BigDecimal("1.20"));
			if (day.getDayOfWeek() == DayOfWeek.FRIDAY || day.getDayOfWeek() == DayOfWeek.SATURDAY)
				rate = rate.multiply(new BigDecimal("1.15"));
			roomAmount = roomAmount.add(rate);

		}

		BigDecimal extras = BigDecimal.ZERO;
		if (request.breakfast())
			extras = extras.add(new BigDecimal(12 * (request.adults() + request.children()) * nights));
		if (request.parking())
			extras = extras.add(new BigDecimal(8 * nights));
		if (request.airportTransfer())
			extras = extras.add(new BigDecimal("45"));

		BigDecimal subtotal = roomAmount.add(extras);
		BigDecimal discount = BigDecimal.ZERO;
		if (guest.isVip())
			discount = discount.add(subtotal.multiply(new BigDecimal("0.10")));
		if ("SUMMER10".equalsIgnoreCase(request.promoCode()))
			discount = discount.add(roomAmount.multiply(new BigDecimal("0.10")));
		if (nights >= 7)
			discount = discount.add(roomAmount.multiply(new BigDecimal("0.07")));
		BigDecimal total = subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);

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
		r.setRoomAmount(roomAmount.setScale(2, RoundingMode.HALF_UP));
		r.setExtrasAmount(extras);
		r.setDiscountAmount(discount.setScale(2, RoundingMode.HALF_UP));
		r.setTotalAmount(total);
		r.setPaidAmount(BigDecimal.ZERO);
		r.setPaymentStatus(PaymentStatus.UNPAID);
		r.setStatus(request.deposit() != null && request.deposit().compareTo(BigDecimal.ZERO) > 0 ? ReservationStatus.CONFIRMED
				: ReservationStatus.PENDING);
		r.setCreatedAt(now);
		r.setUpdatedAt(now);
		r = reservations.save(r);

		if (request.deposit() != null && request.deposit().compareTo(BigDecimal.ZERO) > 0)
			recordPaymentInternal(r, request.deposit(), request.paymentMethod(), "DEPOSIT-" + r.getCode(), request.actor());

		events.save(new HotelEvent("RESERVATION", r.getId(), "CREATED", request.actor(),
				"room=" + room.getNumber() + ", total=" + total, now));

		if (request.sendConfirmation())
			outbox.add("TO=" + guest.getEmail() + "|SUBJECT=Reservation " + r.getCode() + "|BODY=Stay " + request.checkIn()
					+ " to " + request.checkOut() + ", total EUR " + total);

		return r;

	}

	// replaced all parameters with the ReservationUpdateRequest object
	public Reservation updateReservation(ReservationUpdateRequest request) {

		Reservation r = getReservation(request.id());
		List<String> errors = new ArrayList<>();

		if (request.roomId() == null)
			errors.add("Room is required");
		if (request.checkIn() == null)
			errors.add("Check-in date is required");
		if (request.checkOut() == null)
			errors.add("Check-out date is required");

		if (request.checkIn() != null && request.checkOut() != null && !request.checkOut().isAfter(request.checkIn()))
			errors.add("Check-out must be after check-in");
		if (request.checkIn() != null && request.checkIn().isBefore(LocalDate.now()))
			errors.add("Check-in cannot be in the past");

		if (request.adults() < 1)
			errors.add("At least one adult is required");
		if (request.children() < 0)
			errors.add("Children cannot be negative");
		if (request.specialRequests() != null && request.specialRequests().length() > 1000)
			errors.add("Special requests must not exceed 1000 characters");
		if (request.source() == null || !List.of("DIRECT", "PHONE", "BOOKING_SITE", "AGENCY").contains(request.source()))
			errors.add("A valid source is required");

		if (!errors.isEmpty())
			throw new IllegalArgumentException(String.join("; ", errors));
		if (r.getStatus() == ReservationStatus.CHECKED_OUT || r.getStatus() == ReservationStatus.CANCELLED)
			throw new IllegalStateException("Completed or cancelled reservation cannot be edited");

		Room room = rooms.findById(request.roomId()).orElseThrow(() -> new IllegalArgumentException("Room not found"));
		if (!room.isActive())
			throw new IllegalStateException("Inactive room cannot be reserved");
		if (request.adults() + request.children() > room.getCapacity())
			throw new IllegalArgumentException("Guest count exceeds room capacity");

		if (reservations.overlapping(request.roomId(), request.checkIn(), request.checkOut()).stream().anyMatch(x -> !x.getId().equals(request.id())))
			throw new IllegalStateException("Room is not available for these dates");

		long nights = Duration.between(request.checkIn().atStartOfDay(), request.checkOut().atStartOfDay()).toDays();
		BigDecimal roomAmount = BigDecimal.ZERO;

		for (int i = 0; i < nights; i++) {
			LocalDate day = request.checkIn().plusDays(i);
			BigDecimal rate = room.getBasePrice();
			int month = day.getMonthValue();
			if (month == 7 || month == 8)
				rate = rate.multiply(new BigDecimal("1.40"));
			else if (month == 6 || month == 9)
				rate = rate.multiply(new BigDecimal("1.20"));
			if (day.getDayOfWeek() == DayOfWeek.FRIDAY || day.getDayOfWeek() == DayOfWeek.SATURDAY)
				rate = rate.multiply(new BigDecimal("1.15"));
			roomAmount = roomAmount.add(rate);

		}

		BigDecimal extras = BigDecimal.ZERO;
		if (request.breakfast())
			extras = extras.add(new BigDecimal(12 * (request.adults() + request.children()) * nights));
		if (request.parking())
			extras = extras.add(new BigDecimal(8 * nights));
		if (request.airportTransfer())
			extras = extras.add(new BigDecimal("45"));
		BigDecimal subtotal = roomAmount.add(extras);
		BigDecimal discount = BigDecimal.ZERO;
		if (r.getGuest().isVip())
			discount = discount.add(subtotal.multiply(new BigDecimal("0.10")));
		if ("SUMMER10".equalsIgnoreCase(request.promoCode()))
			discount = discount.add(roomAmount.multiply(new BigDecimal("0.10")));
		if (nights >= 7)
			discount = discount.add(roomAmount.multiply(new BigDecimal("0.07")));
		BigDecimal total = subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);

		String changes = "room=" + r.getRoom().getNumber() + "->" + room.getNumber() + ", dates=" + r.getCheckInDate()
				+ "/" + r.getCheckOutDate() + "->" + request.checkIn() + "/" + request.checkOut() + ", total=" + r.getTotalAmount() + "->"
				+ total;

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
		r.setRoomAmount(roomAmount.setScale(2, RoundingMode.HALF_UP));
		r.setExtrasAmount(extras);
		r.setDiscountAmount(discount.setScale(2, RoundingMode.HALF_UP));
		r.setTotalAmount(total);
		r.setUpdatedAt(LocalDateTime.now());
		reservations.save(r);
		events.save(new HotelEvent("RESERVATION", request.id(), "UPDATED", request.actor(), changes, LocalDateTime.now()));
		if (request.notifyGuest())
			outbox.add("TO=" + r.getGuest().getEmail() + "|SUBJECT=Reservation updated|BODY=" + changes);
		return r;

	}

	public Reservation cancelReservation(Long id, String reason, boolean waiveFee, boolean refund, String actor,
			boolean notifyGuest) {

		Reservation r = getReservation(id);
		if (r.getStatus() == ReservationStatus.CHECKED_IN || r.getStatus() == ReservationStatus.CHECKED_OUT)
			throw new IllegalStateException("Checked-in or completed stay cannot be cancelled");
		if (r.getStatus() == ReservationStatus.CANCELLED)
			throw new IllegalStateException("Reservation is already cancelled");
		if (reason == null || reason.trim().length() < 5)
			throw new IllegalArgumentException("Cancellation reason must have at least 5 characters");

		BigDecimal fee = BigDecimal.ZERO;
		long days = Duration.between(LocalDate.now().atStartOfDay(), r.getCheckInDate().atStartOfDay()).toDays();
		if (!waiveFee) {
			if (days < 1)
				fee = r.getTotalAmount();
			else if (days < 3)
				fee = r.getTotalAmount().multiply(new BigDecimal("0.50"));
			else if (days < 7)
				fee = r.getRoomAmount().divide(
						new BigDecimal(
								Math.max(1,
										Duration.between(r.getCheckInDate().atStartOfDay(),
												r.getCheckOutDate().atStartOfDay()).toDays())),
						2, RoundingMode.HALF_UP);

		}

		BigDecimal refundAmount = r.getPaidAmount().subtract(fee).max(BigDecimal.ZERO);
		if (refund && refundAmount.compareTo(BigDecimal.ZERO) > 0) {
			payments.save(new Payment(r, refundAmount.negate(), "REFUND", "CANCEL-" + r.getCode(), LocalDateTime.now(),
					true));
			r.setPaidAmount(r.getPaidAmount().subtract(refundAmount));
			r.setPaymentStatus(PaymentStatus.REFUNDED);

		}

		r.setStatus(ReservationStatus.CANCELLED);
		r.setUpdatedAt(LocalDateTime.now());
		reservations.save(r);
		events.save(new HotelEvent("RESERVATION", id, "CANCELLED", actor,
				"reason=" + reason.trim() + ", fee=" + fee + ", refund=" + refundAmount, LocalDateTime.now()));
		if (notifyGuest)
			outbox.add("TO=" + r.getGuest().getEmail() + "|SUBJECT=Reservation cancelled|BODY=Cancellation fee EUR "
					+ fee + ", refund EUR " + refundAmount);
		return r;

	}

	public Reservation checkIn(Long id, int actualAdults, int actualChildren, String documentNumber,
			boolean roomInspected, String notes, String actor, boolean sendWelcome) {

		Reservation r = getReservation(id);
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
		events.save(new HotelEvent("RESERVATION", id, "CHECKED_IN", actor,
				"guests=" + (actualAdults + actualChildren) + ", notes=" + clean(notes), LocalDateTime.now()));
		if (sendWelcome)
			outbox.add("TO=" + r.getGuest().getEmail() + "|SUBJECT=Welcome|BODY=Welcome to our hotel. Room "
					+ r.getRoom().getNumber());
		return r;

	}

	public Reservation checkOut(Long id, BigDecimal minibar, BigDecimal damages, BigDecimal lateFee,
			String paymentMethod, String paymentReference, String actor, boolean emailInvoice) {

		Reservation r = getReservation(id);
		if (r.getStatus() != ReservationStatus.CHECKED_IN)
			throw new IllegalStateException("Only checked-in reservations can check out");
		if (minibar == null || minibar.signum() < 0 || damages == null || damages.signum() < 0 || lateFee == null
				|| lateFee.signum() < 0)
			throw new IllegalArgumentException("Charges cannot be negative");
		BigDecimal charges = minibar.add(damages).add(lateFee);
		r.setTotalAmount(r.getTotalAmount().add(charges));
		BigDecimal balance = r.getTotalAmount().subtract(r.getPaidAmount());
		if (balance.signum() > 0)
			recordPaymentInternal(r, balance, paymentMethod, paymentReference, actor);
		r.setStatus(ReservationStatus.CHECKED_OUT);
		r.setActualCheckOut(LocalDateTime.now());
		r.setUpdatedAt(LocalDateTime.now());
		r.getRoom().setClean(false);
		r.getGuest().setStays(r.getGuest().getStays() + 1);
		r.getGuest().setLoyaltyPoints(r.getGuest().getLoyaltyPoints() + r.getTotalAmount().intValue() / 10);
		reservations.save(r);
		rooms.save(r.getRoom());
		guests.save(r.getGuest());
		events.save(new HotelEvent("RESERVATION", id, "CHECKED_OUT", actor,
				"extra charges=" + charges + ", total=" + r.getTotalAmount(), LocalDateTime.now()));
		if (emailInvoice)
			outbox.add("TO=" + r.getGuest().getEmail() + "|SUBJECT=Invoice " + r.getCode() + "|BODY=Total EUR "
					+ r.getTotalAmount() + ", paid EUR " + r.getPaidAmount());
		return r;

	}

	public Payment recordPayment(Long id, BigDecimal amount, String method, String reference, String actor,
			boolean sendReceipt) {
		Reservation r = getReservation(id);
		Payment p = recordPaymentInternal(r, amount, method, reference, actor);
		if (sendReceipt)
			outbox.add("TO=" + r.getGuest().getEmail() + "|SUBJECT=Payment receipt|BODY=Received EUR " + amount
					+ " for " + r.getCode());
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
		events.save(new HotelEvent("PAYMENT", p.getId(), "RECEIVED", actor,
				"reservation=" + r.getCode() + ", amount=" + amount, LocalDateTime.now()));
		return p;

	}

	// replaced guest-related parameters with the GuestDetails object
	public Guest createGuest(GuestDetails details, String actor, boolean sendWelcome) {
		List<String> e = new ArrayList<>();
		if (details.firstName() == null || details.firstName().trim().length() < 2)
			e.add("First name must contain at least 2 characters");
		if (details.lastName() == null || details.lastName().trim().length() < 2)
			e.add("Last name must contain at least 2 characters");
		if (details.email() == null || !details.email().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))
			e.add("Valid email is required");
		if (details.email() != null && guests.findByEmailIgnoreCase(details.email().trim()).isPresent())
			e.add("Email already registered");
		if (details.phone() != null && !details.phone().isBlank() && !details.phone().matches("[+0-9 ()-]{7,25}"))
			e.add("Invalid phone");
		if (details.country() == null || details.country().isBlank())
			e.add("Country is required");
		if (!e.isEmpty())
			throw new IllegalArgumentException(String.join("; ", e));
		Guest g = new Guest(details.firstName().trim(), details.lastName().trim(), details.email().trim().toLowerCase(), clean(details.phone()), details.country().trim(),
				clean(details.documentNumber()));
		g.setVip(details.vip());
		g = guests.save(g);
		events.save(new HotelEvent("GUEST", g.getId(), "CREATED", actor, "email=" + g.getEmail() + ", vip=" + details.vip(),
				LocalDateTime.now()));
		if (sendWelcome)
			outbox.add("TO=" + g.getEmail() + "|SUBJECT=Welcome|BODY=Welcome " + g.getFirstName());
		return g;

	}

	// replaced guest-related parameters with the GuestDetails object
	public Guest updateGuest(Long id, GuestDetails details, String actor, boolean sendNotice) {
		Guest g = getGuest(id);
		List<String> e = new ArrayList<>();
		if (details.firstName() == null || details.firstName().trim().length() < 2)
			e.add("First name must contain at least 2 characters");
		if (details.lastName() == null || details.lastName().trim().length() < 2)
			e.add("Last name must contain at least 2 characters");
		if (details.email() == null || !details.email().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))
			e.add("Valid email is required");
		Optional<Guest> old = details.email() == null ? Optional.empty() : guests.findByEmailIgnoreCase(details.email().trim());
		if (old.isPresent() && !old.get().getId().equals(id))
			e.add("Email already registered");
		if (details.phone() != null && !details.phone().isBlank() && !details.phone().matches("[+0-9 ()-]{7,25}"))
			e.add("Invalid phone");
		if (details.country() == null || details.country().isBlank())
			e.add("Country is required");
		if (!e.isEmpty())
			throw new IllegalArgumentException(String.join("; ", e));
		String changes = g.getEmail() + "->" + details.email();
		g.setFirstName(details.firstName().trim());
		g.setLastName(details.lastName().trim());
		g.setEmail(details.email().trim().toLowerCase());
		g.setPhone(clean(details.phone()));
		g.setCountry(details.country().trim());
		g.setDocumentNumber(clean(details.documentNumber()));
		g.setVip(details.vip());
		guests.save(g);
		events.save(new HotelEvent("GUEST", id, "UPDATED", actor, changes, LocalDateTime.now()));
		if (sendNotice)
			outbox.add("TO=" + g.getEmail() + "|SUBJECT=Profile updated|BODY=Your guest profile was updated");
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
		events.save(new HotelEvent("REPORT", null, "GENERATED", "manager",
				"period=" + from + "/" + to + ", rows=" + list.size(), LocalDateTime.now()));
		return b.toString();

	}

	public void markRoomClean(Long id, boolean inspected, String employee) {
		Room r = rooms.findById(id).orElseThrow(() -> new IllegalArgumentException("Room not found"));
		if (!inspected)
			throw new IllegalArgumentException("Room inspection is required");
		r.setClean(true);
		rooms.save(r);
		events.save(new HotelEvent("ROOM", id, "CLEANED", employee, "room=" + r.getNumber(), LocalDateTime.now()));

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
		return events.findTop100ByOrderByOccurredAtDesc();

	}

	public List<String> outbox() {
		return List.copyOf(outbox);

	}

	public void clearOutbox() {
		outbox.clear();

	}

	private String clean(String s) {
		return s == null || s.isBlank() ? null : s.trim();

	}

}
