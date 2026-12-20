package gr.uoi.cse.hotel.web;

import gr.uoi.cse.hotel.dto.*;
import gr.uoi.cse.hotel.model.Guest;
import gr.uoi.cse.hotel.model.Reservation;
import gr.uoi.cse.hotel.model.Room;
import gr.uoi.cse.hotel.service.HotelManager;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HotelControllerTest {

	RecordingHotelManager manager = new RecordingHotelManager();
	MockMvc mvc;

	@BeforeEach
	void setup() {
		Reservation saved = new Reservation();
		saved.setCode("RSV-X");
		ReflectionTestUtils.setField(saved, "id", 7L);
		manager.returnedReservation = saved;
		mvc = MockMvcBuilders.standaloneSetup(new HotelController(manager))
				.setViewResolvers(new InternalResourceViewResolver("/WEB-INF/views/", ".html")).build();
	}

	// added test to verify that the reservation form binds to the new request DTO
	@Test
	void createReservationBindsFormToReservationRequest() throws Exception {
		mvc.perform(post("/reservations").param("guestId", "1").param("roomId", "2")
				.param("checkIn", "2027-02-01").param("checkOut", "2027-02-03").param("adults", "2")
				.param("children", "1").param("breakfast", "true").param("parking", "true")
				.param("airportTransfer", "true").param("source", "DIRECT").param("deposit", "25.00")
				.param("paymentMethod", "CASH").param("sendConfirmation", "false"))
				.andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/reservations/7"));

		ReservationRequest request = manager.createdReservation;
		assertEquals(1L, request.guestId());
		assertEquals(2L, request.roomId());
		assertEquals(LocalDate.of(2027, 2, 1), request.checkIn());
		assertEquals(LocalDate.of(2027, 2, 3), request.checkOut());
		assertEquals(2, request.adults());
		assertEquals(1, request.children());
		assertTrue(request.breakfast());
		assertTrue(request.parking());
		assertTrue(request.airportTransfer());
		assertEquals("DIRECT", request.source());
		assertEquals(new BigDecimal("25.00"), request.deposit());
		assertEquals("CASH", request.paymentMethod());
		assertEquals("reception", request.actor());
		assertFalse(request.sendConfirmation());

	}

	// added test to verify that the edit form keeps the path id and the original default flags
	@Test
	void updateReservationBindsFormAndUsesPathId() throws Exception {
		mvc.perform(post("/reservations/9").param("roomId", "2").param("checkIn", "2027-02-01")
				.param("checkOut", "2027-02-03").param("adults", "1").param("source", "PHONE"))
				.andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/reservations/9"));

		ReservationUpdateRequest request = manager.updatedReservation;
		assertEquals(9L, request.id());
		assertEquals(2L, request.roomId());
		assertEquals("PHONE", request.source());
		assertEquals("reception", request.actor());
		assertTrue(request.notifyGuest());

	}

	// added test to verify that the guest form binds to GuestDetails
	@Test
	void createGuestBindsFormToGuestDetails() throws Exception {
		mvc.perform(post("/guests").param("firstName", "Nikos").param("lastName", "Pappas")
				.param("email", "nikos@example.com").param("phone", "+30 6900000000").param("country", "Greece")
				.param("documentNumber", "AB123").param("vip", "true").param("sendWelcome", "false"))
				.andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/guests"));

		GuestDetails details = manager.createdGuest;
		assertEquals("Nikos", details.firstName());
		assertEquals("Pappas", details.lastName());
		assertEquals("nikos@example.com", details.email());
		assertEquals("+30 6900000000", details.phone());
		assertEquals("Greece", details.country());
		assertEquals("AB123", details.documentNumber());
		assertTrue(details.vip());
		assertEquals("reception", manager.guestActor);
		assertFalse(manager.guestWelcome);

	}

	// added test to verify that the quote query parameters bind to PriceQuoteRequest
	@Test
	void quoteBindsQueryToPriceQuoteRequest() throws Exception {
		mvc.perform(get("/quote").param("roomId", "2").param("checkIn", "2027-02-01")
				.param("checkOut", "2027-02-03").param("breakfast", "true").param("transfer", "true")
				.param("vip", "true"))
				.andExpect(status().isOk()).andExpect(model().attribute("quote", new BigDecimal("123.45")));

		PriceQuoteRequest request = manager.quotedRequest;
		assertEquals(2L, request.roomId());
		assertEquals(LocalDate.of(2027, 2, 1), request.checkIn());
		assertEquals(LocalDate.of(2027, 2, 3), request.checkOut());
		assertEquals(1, request.adults());
		assertEquals(0, request.children());
		assertTrue(request.breakfast());
		assertTrue(request.transfer());
		assertTrue(request.vip());

	}

	// added test to verify that the check-in form binds to CheckInRequest
	@Test
	void checkInBindsFormToCheckInRequest() throws Exception {
		mvc.perform(post("/reservations/9/check-in").param("actualAdults", "2").param("actualChildren", "1")
				.param("documentNumber", "AB12345").param("roomInspected", "true").param("notes", "late arrival"))
				.andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/reservations/9"));

		CheckInRequest request = manager.checkedInRequest;
		assertEquals(9L, manager.checkedInId);
		assertEquals(2, request.actualAdults());
		assertEquals(1, request.actualChildren());
		assertEquals("AB12345", request.documentNumber());
		assertTrue(request.roomInspected());
		assertEquals("late arrival", request.notes());
		assertEquals("reception", request.actor());
		assertTrue(request.sendWelcome());

	}

	// added test to verify that the check-out form binds to CheckOutRequest
	@Test
	void checkOutBindsFormToCheckOutRequest() throws Exception {
		mvc.perform(post("/reservations/9/check-out").param("minibar", "5.00").param("damages", "0")
				.param("lateFee", "2.50").param("paymentMethod", "CASH").param("paymentReference", "OUT-1"))
				.andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/reservations/9"));

		CheckOutRequest request = manager.checkedOutRequest;
		assertEquals(9L, manager.checkedOutId);
		assertEquals(new BigDecimal("5.00"), request.minibar());
		assertEquals(BigDecimal.ZERO, request.damages());
		assertEquals(new BigDecimal("2.50"), request.lateFee());
		assertEquals("CASH", request.paymentMethod());
		assertEquals("OUT-1", request.paymentReference());
		assertEquals("reception", request.actor());
		assertTrue(request.emailInvoice());

	}

	// Hand-written test double that records the DTOs passed by the controller
	static class RecordingHotelManager extends HotelManager {

		ReservationRequest createdReservation;
		ReservationUpdateRequest updatedReservation;
		GuestDetails createdGuest;
		String guestActor;
		boolean guestWelcome;
		PriceQuoteRequest quotedRequest;
		CheckInRequest checkedInRequest;
		CheckOutRequest checkedOutRequest;
		Long checkedInId;
		Long checkedOutId;
		Reservation returnedReservation;
		List<Room> rooms = List.of();

		RecordingHotelManager() {
			super(null, null, null, null, null);
		}

		@Override
		public Reservation createReservation(ReservationRequest request) {
			createdReservation = request;
			return returnedReservation;
		}

		@Override
		public Reservation updateReservation(ReservationUpdateRequest request) {
			updatedReservation = request;
			return returnedReservation;
		}

		@Override
		public Guest createGuest(GuestDetails details, String actor, boolean sendWelcome) {
			createdGuest = details;
			guestActor = actor;
			guestWelcome = sendWelcome;
			return null;
		}

		@Override
		public BigDecimal quoteReservation(PriceQuoteRequest request) {
			quotedRequest = request;
			return new BigDecimal("123.45");
		}

		@Override
		public List<Room> activeRooms() {
			return rooms;
		}

		@Override
		public Reservation checkIn(Long id, CheckInRequest request) {
			checkedInId = id;
			checkedInRequest = request;
			return null;
		}

		@Override
		public Reservation checkOut(Long id, CheckOutRequest request) {
			checkedOutId = id;
			checkedOutRequest = request;
			return null;
		}
	}

}
