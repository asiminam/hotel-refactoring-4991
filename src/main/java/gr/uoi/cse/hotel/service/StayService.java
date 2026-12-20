package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.dto.CheckInRequest;
import gr.uoi.cse.hotel.dto.CheckOutRequest;
import gr.uoi.cse.hotel.model.*;
import gr.uoi.cse.hotel.repository.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

// Service that manages check-in and check-out operations
public class StayService {

	private final ReservationRepository reservations;
	private final GuestRepository guests;
	private final RoomRepository rooms;
	private final PaymentService payments;
	private final EventRecorder recorder;
	private final GuestNotifier notifier;

	public StayService(ReservationRepository reservations, GuestRepository guests, RoomRepository rooms,
			PaymentService payments, EventRecorder recorder, GuestNotifier notifier) {
		this.reservations = reservations;
		this.guests = guests;
		this.rooms = rooms;
		this.payments = payments;
		this.recorder = recorder;
		this.notifier = notifier;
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
			payments.recordPaymentInternal(r, balance, request.paymentMethod(), request.paymentReference(),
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

	private Reservation getReservation(Long id) {
		return reservations.findById(id).orElseThrow(() -> new IllegalArgumentException("Reservation not found"));

	}

	private String clean(String s) {
		return s == null || s.isBlank() ? null : s.trim();

	}
}
