package gr.uoi.cse.hotel.dto;

import gr.uoi.cse.hotel.model.Room;

import java.time.LocalDate;

public record PricingRequest(
		Room room,
		LocalDate checkIn,
		LocalDate checkOut,
		int adults,
		int children,
		boolean breakfast,
		boolean parking,
		boolean transfer,
		String promoCode,
		boolean vip) {
}
