package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.dto.CheckInRequest;
import gr.uoi.cse.hotel.dto.CheckOutRequest;
import gr.uoi.cse.hotel.dto.GuestDetails;
import gr.uoi.cse.hotel.dto.PriceQuoteRequest;
import gr.uoi.cse.hotel.dto.ReservationRequest;
import gr.uoi.cse.hotel.dto.ReservationUpdateRequest;
import gr.uoi.cse.hotel.model.*;
import gr.uoi.cse.hotel.repository.*;
import org.junit.jupiter.api.*;
import org.mockito.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class HotelManagerTest {

	RoomRepository rooms = mock(RoomRepository.class);
	GuestRepository guests = mock(GuestRepository.class);
	ReservationRepository reservations = mock(ReservationRepository.class);
	PaymentRepository payments = mock(PaymentRepository.class);
	EventRepository events = mock(EventRepository.class);
	HotelManager manager;

	Room room;
	Guest guest;

	@BeforeEach
	void setup() {
		manager = new HotelManager(rooms, guests, reservations, payments, events);
		room = new Room("102", RoomType.DOUBLE, 2, new BigDecimal("100"));
		guest = new Guest("Maria", "Doe", "maria@example.com", "6900000000", "Greece", "AA123");
		when(rooms.findById(1L)).thenReturn(Optional.of(room));
		when(guests.findById(1L)).thenReturn(Optional.of(guest));
		when(reservations.overlapping(anyLong(), any(), any())).thenReturn(List.of());
		when(reservations.save(any())).thenAnswer(x -> x.getArgument(0));
		when(guests.save(any())).thenAnswer(x -> x.getArgument(0));
		when(payments.save(any())).thenAnswer(x -> x.getArgument(0));

	}

	@Test
	void rejectsDepartureBeforeArrival() {
		// removed parameters for the quoteReservation method
		IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> manager.quoteReservation(
				new PriceQuoteRequest(1L, LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 3), 1, 0, false, false,
						false, null, false)));
		assertTrue(e.getMessage().contains("Check-out"));

	}

	@Test
	void rejectsCapacityOverflow() {
		// removed parameters for the quoteReservation method
		assertThrows(IllegalArgumentException.class, () -> manager.quoteReservation(
			new PriceQuoteRequest(1L, LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 6), 2, 1, false, false,
					false, null, false)));

	}

	@Test
	void calculatesTwoOrdinaryWeekNights() {
		// removed parameters for the quoteReservation method
		BigDecimal result = manager.quoteReservation(new PriceQuoteRequest(1L, LocalDate.of(2027, 2, 1),
				LocalDate.of(2027, 2, 3), 1, 0, false, false, false, null, false));
		assertEquals(new BigDecimal("200.00"), result);

	}

	@Test
	void addsBreakfastPerPersonPerNight() {
		BigDecimal result = manager.quoteReservation(new PriceQuoteRequest(1L, LocalDate.of(2027, 2, 1),
				LocalDate.of(2027, 2, 3), 2, 0, true, false, false, null, false));
		assertEquals(new BigDecimal("248.00"), result);

	}

	@Test
	void appliesVipDiscountToRoomAndExtras() {
		BigDecimal result = manager.quoteReservation(new PriceQuoteRequest(1L, LocalDate.of(2027, 2, 1),
				LocalDate.of(2027, 2, 3), 1, 0, true, false, false, null, true));
		assertEquals(new BigDecimal("201.60"), result);

	}

	@Test
	void includesFridayWeekendSurcharge() {
		BigDecimal result = manager.quoteReservation(new PriceQuoteRequest(1L, LocalDate.of(2027, 2, 5),
				LocalDate.of(2027, 2, 6), 1, 0, false, false, false, null, false));
		assertEquals(new BigDecimal("115.00"), result);

	}

	@Test
	void detectsOverlappingReservation() {
		when(reservations.overlapping(anyLong(), any(), any())).thenReturn(List.of(new Reservation()));
		assertThrows(IllegalStateException.class, () -> manager.createReservation(
				new ReservationRequest(1L, 1L, LocalDate.now().plusDays(5), LocalDate.now().plusDays(7), 1, 0, false,
						false, false, null, "DIRECT", null, BigDecimal.ZERO, "CARD", "test", false)));

	}

	@Test
	void createsPendingReservationWithoutDeposit() {
		Reservation result = manager.createReservation(new ReservationRequest(1L, 1L, LocalDate.now().plusDays(30),
				LocalDate.now().plusDays(32), 1, 0, false, false, false, "quiet", "DIRECT", null, BigDecimal.ZERO,
				"CARD", "test", true));
		assertEquals(ReservationStatus.PENDING, result.getStatus());
		assertEquals(PaymentStatus.UNPAID, result.getPaymentStatus());
		assertEquals(BigDecimal.ZERO, result.getPaidAmount());
		assertEquals(1, manager.outbox().size());
		verify(events).save(any(HotelEvent.class));

	}

	@Test
	void paymentConfirmsPendingReservation() {
		Reservation r = reservation(ReservationStatus.PENDING, new BigDecimal("200"));
		when(reservations.findById(5L)).thenReturn(Optional.of(r));
		manager.recordPayment(5L, new BigDecimal("50"), "CARD", "TX-1", "test", false);
		assertEquals(ReservationStatus.CONFIRMED, r.getStatus());
		assertEquals(PaymentStatus.PARTIALLY_PAID, r.getPaymentStatus());
		assertEquals(new BigDecimal("50"), r.getPaidAmount());

	}

	@Test
	void fullPaymentMarksReservationPaid() {
		Reservation r = reservation(ReservationStatus.CONFIRMED, new BigDecimal("200"));
		r.setPaidAmount(new BigDecimal("50"));
		when(reservations.findById(5L)).thenReturn(Optional.of(r));
		manager.recordPayment(5L, new BigDecimal("150"), "CASH", "RCPT-1", "test", false);
		assertEquals(PaymentStatus.PAID, r.getPaymentStatus());

	}

	@Test
	void cannotCancelCheckedInStay() {
		Reservation r = reservation(ReservationStatus.CHECKED_IN, new BigDecimal("200"));
		when(reservations.findById(5L)).thenReturn(Optional.of(r));
		assertThrows(IllegalStateException.class,
				() -> manager.cancelReservation(5L, "changed plans", false, true, "test", false));

	}

	@Test
	void cancellationRequiresMeaningfulReason() {
		Reservation r = reservation(ReservationStatus.CONFIRMED, new BigDecimal("200"));
		when(reservations.findById(5L)).thenReturn(Optional.of(r));
		assertThrows(IllegalArgumentException.class,
				() -> manager.cancelReservation(5L, "no", false, true, "test", false));

	}

	@Test
	void checkoutAddsChargesAndLoyaltyPoints() {
		Reservation r = reservation(ReservationStatus.CHECKED_IN, new BigDecimal("200"));
		r.setPaidAmount(new BigDecimal("200"));
		r.setPaymentStatus(PaymentStatus.PAID);
		when(reservations.findById(5L)).thenReturn(Optional.of(r));
		manager.checkOut(5L, new CheckOutRequest(new BigDecimal("10"), BigDecimal.ZERO, new BigDecimal("5"), "CARD",
				"OUT-1", "test", false));
		assertEquals(new BigDecimal("215"), r.getTotalAmount());
		assertEquals(ReservationStatus.CHECKED_OUT, r.getStatus());
		assertEquals(1, guest.getStays());
		assertEquals(21, guest.getLoyaltyPoints());

	}

	// added test for checkIn after moving the form values into CheckInRequest
	@Test
	void checkInMarksStayAndRoomState() {
		Reservation r = reservation(ReservationStatus.CONFIRMED, new BigDecimal("200"));
		r.setCheckInDate(LocalDate.now());
		r.setCheckOutDate(LocalDate.now().plusDays(2));
		when(reservations.findById(5L)).thenReturn(Optional.of(r));

		manager.checkIn(5L, new CheckInRequest(1, 0, "AB12345", true, null, "test", false));

		assertEquals(ReservationStatus.CHECKED_IN, r.getStatus());
		assertFalse(room.isClean());
		assertEquals("AB12345", guest.getDocumentNumber());

	}

	@Test
	void reportRejectsReversedPeriod() {
		assertThrows(IllegalArgumentException.class, () -> manager.managementReport(LocalDate.of(2027, 2, 2),
				LocalDate.of(2027, 2, 1), false, true, "TEXT"));

	}

	// added test for updateReservation method to ensure it changes room and dates correctly
	@Test
	void updateReservationChangesRoomAndDates() {
		Reservation r = reservation(ReservationStatus.CONFIRMED, new BigDecimal("200"));
		when(reservations.findById(5L)).thenReturn(Optional.of(r));
		Room other = new Room("201", RoomType.FAMILY, 4, new BigDecimal("135"));
		when(rooms.findById(2L)).thenReturn(Optional.of(other));

		LocalDate in = LocalDate.now().plusDays(20);
		LocalDate out = LocalDate.now().plusDays(22);
		manager.updateReservation(new ReservationUpdateRequest(5L, 2L, in, out, 2, 1, true, false, false, "kids",
				"DIRECT", null, "test", false));

		assertEquals(other, r.getRoom());
		assertEquals(in, r.getCheckInDate());
		assertEquals(out, r.getCheckOutDate());
		assertEquals(2, r.getAdults());
		assertEquals(1, r.getChildren());
		assertTrue(r.isBreakfast());

	}

	// added test to keep the original rule that cancelled reservations cannot be edited
	@Test
	void cannotEditCancelledReservation() {
		Reservation r = reservation(ReservationStatus.CANCELLED, new BigDecimal("200"));
		when(reservations.findById(5L)).thenReturn(Optional.of(r));
		LocalDate in = LocalDate.now().plusDays(20);
		LocalDate out = LocalDate.now().plusDays(22);

		assertThrows(IllegalStateException.class, () -> manager.updateReservation(
				new ReservationUpdateRequest(5L, 1L, in, out, 1, 0, false, false, false, null, "DIRECT", null,
						"test", false)));

	}

	// added test to ensure that checked-out reservations cannot be edited
	@Test
	void cannotEditCheckedOutReservation() {
		Reservation r = reservation(ReservationStatus.CHECKED_OUT, new BigDecimal("200"));
		when(reservations.findById(5L)).thenReturn(Optional.of(r));
		LocalDate in = LocalDate.now().plusDays(20);
		LocalDate out = LocalDate.now().plusDays(22);

		assertThrows(IllegalStateException.class, () -> manager.updateReservation(
				new ReservationUpdateRequest(5L, 1L, in, out, 1, 0, false, false, false, null, "DIRECT", null,
						"test", false)));

	}

	// added test for createGuest method to ensure it creates a guest with correct details and adds to outbox
	@Test
	void createsGuestFromDetails() {
		GuestDetails details = new GuestDetails("Nikos", "Pappas", "nikos@example.com", "+30 6900000000", "Greece",
				"AB123", false);
		Guest created = manager.createGuest(details, "test", true);

		assertEquals("Nikos", created.getFirstName());
		assertEquals("nikos@example.com", created.getEmail());
		assertFalse(created.isVip());
		assertEquals(1, manager.outbox().size());

	}

	// added test for updateGuest method to ensure it updates guest details correctly
	@Test
	void updateGuestChangesProfile() {
		Guest existing = new Guest("Maria", "Doe", "maria@example.com", "6900000000", "Greece", "AA123");
		when(guests.findById(5L)).thenReturn(Optional.of(existing));
		GuestDetails details = new GuestDetails("Anna", "Doe", "anna@example.com", "+30 6910000000", "Italy", "BB456",
				true);

		Guest updated = manager.updateGuest(5L, details, "test", false);

		assertEquals("Anna", updated.getFirstName());
		assertEquals("anna@example.com", updated.getEmail());
		assertTrue(updated.isVip());

	}

	// added test to keep the original error message order after moving email uniqueness into GuestValidator
	@Test
	void guestValidationKeepsOriginalErrorMessageOrder() {
		when(guests.findByEmailIgnoreCase("maria@example.com")).thenReturn(Optional.of(guest));
		GuestDetails details = new GuestDetails("Nikos", "Pappas", "maria@example.com", "12", "Greece", "AB123",
				false);

		IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
				() -> manager.createGuest(details, "test", false));

		assertEquals("Email already registered; Invalid phone", e.getMessage());

	}

	private Reservation reservation(ReservationStatus status, BigDecimal total) {
		Reservation r = new Reservation();
		r.setGuest(guest);
		r.setRoom(room);
		r.setCode("RSV-X");
		r.setStatus(status);
		r.setPaymentStatus(PaymentStatus.UNPAID);
		r.setPaidAmount(BigDecimal.ZERO);
		r.setTotalAmount(total);
		r.setRoomAmount(total);
		r.setCheckInDate(LocalDate.now().plusDays(10));
		r.setCheckOutDate(LocalDate.now().plusDays(12));
		return r;

	}

}
