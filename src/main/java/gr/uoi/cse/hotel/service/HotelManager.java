package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.dto.*;
import gr.uoi.cse.hotel.model.*;
import gr.uoi.cse.hotel.repository.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Service
@Transactional
public class HotelManager {

	// extracted reservation operations into ReservationService
	private final ReservationService reservations;
	// extracted check-in and check-out into StayService
	private final StayService stays;
	// extracted guest operations into GuestService
	private final GuestService guests;
	// extracted payment operations into PaymentService
	private final PaymentService payments;
	// extracted report generation into ReportService
	private final ReportService reports;
	// extracted room operations into RoomService
	private final RoomService rooms;

	// replaced the event and outbox fields with the new services
	private final EventRecorder recorder;
	private final GuestNotifier notifier;

	public HotelManager(RoomRepository r, GuestRepository g, ReservationRepository b, PaymentRepository p,
			EventRepository e) {
		// replaced the repository fields with the new service fields
		recorder = new EventRecorder(e);
		notifier = new GuestNotifier();
		payments = new PaymentService(p, b, recorder, notifier);
		reservations = new ReservationService(r, g, b, new PricingCalculator(), new ReservationValidator(), recorder,
				notifier, payments);
		stays = new StayService(b, g, r, payments, recorder, notifier);
		guests = new GuestService(g, recorder, notifier);
		reports = new ReportService(b, recorder);
		rooms = new RoomService(r, recorder);

	}

	public List<Reservation> searchReservations(String query, String status, LocalDate from, LocalDate to,
			String source, boolean unpaidOnly) {
		return reservations.searchReservations(query, status, from, to, source, unpaidOnly);
	}

	public BigDecimal quoteReservation(PriceQuoteRequest request) {
		return reservations.quoteReservation(request);
	}

	public Reservation createReservation(ReservationRequest request) {
		return reservations.createReservation(request);
	}

	public Reservation updateReservation(ReservationUpdateRequest request) {
		return reservations.updateReservation(request);
	}

	public Reservation cancelReservation(Long id, String reason, boolean waiveFee, boolean refund, String actor,
			boolean notifyGuest) {
		return reservations.cancelReservation(id, reason, waiveFee, refund, actor, notifyGuest);
	}

	public Reservation checkIn(Long id, CheckInRequest request) {
		return stays.checkIn(id, request);
	}

	public Reservation checkOut(Long id, CheckOutRequest request) {
		return stays.checkOut(id, request);
	}

	public Payment recordPayment(Long id, BigDecimal amount, String method, String reference, String actor,
			boolean sendReceipt) {
		return payments.recordPayment(id, amount, method, reference, actor, sendReceipt);
	}

	public Guest createGuest(GuestDetails details, String actor, boolean sendWelcome) {
		return guests.createGuest(details, actor, sendWelcome);
	}

	public Guest updateGuest(Long id, GuestDetails details, String actor, boolean sendNotice) {
		return guests.updateGuest(id, details, actor, sendNotice);
	}

	public String managementReport(LocalDate from, LocalDate to, boolean includeCancelled, boolean details,
			String format) {
		return reports.managementReport(from, to, includeCancelled, details, format);
	}

	public void markRoomClean(Long id, boolean inspected, String employee) {
		rooms.markRoomClean(id, inspected, employee);
	}

	public Reservation getReservation(Long id) {
		return reservations.getReservation(id);
	}

	public Guest getGuest(Long id) {
		return guests.getGuest(id);
	}

	public List<Room> allRooms() {
		return rooms.allRooms();
	}

	public List<Room> activeRooms() {
		return rooms.activeRooms();
	}

	public List<Guest> allGuests() {
		return guests.allGuests();
	}

	public List<Reservation> allReservations() {
		return reservations.allReservations();
	}

	public List<Payment> payments(Long id) {
		return payments.payments(id);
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

}
