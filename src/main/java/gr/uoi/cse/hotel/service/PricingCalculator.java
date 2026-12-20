package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.dto.PriceBreakdown;
import gr.uoi.cse.hotel.model.Room;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Duration;

/**
 * Owns the hotel's pricing rules. Before this class existed the same rate,
 * extra-charge and discount arithmetic was copied into three methods in
 * HotelManager; now quotation, creation and update all share one source of
 * truth.
 */
public class PricingCalculator {

	public PriceBreakdown calculate(Room room, LocalDate checkIn, LocalDate checkOut, int adults, int children,
			boolean breakfast, boolean parking, boolean transfer, String promoCode, boolean vip) {
		long nights = Duration.between(checkIn.atStartOfDay(), checkOut.atStartOfDay()).toDays();
		BigDecimal roomAmount = calculateRoomAmount(room, checkIn, nights);
		BigDecimal extras = calculateExtras(adults, children, nights, breakfast, parking, transfer);
		BigDecimal subtotal = roomAmount.add(extras);
		BigDecimal discount = calculateDiscount(subtotal, roomAmount, nights, vip, promoCode);
		BigDecimal total = subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);
		return new PriceBreakdown(roomAmount.setScale(2, RoundingMode.HALF_UP), extras,
				discount.setScale(2, RoundingMode.HALF_UP), total);
	}

	private BigDecimal calculateRoomAmount(Room room, LocalDate checkIn, long nights) {
		BigDecimal roomAmount = BigDecimal.ZERO;
		for (int i = 0; i < nights; i++) {
			LocalDate day = checkIn.plusDays(i);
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
		return roomAmount;
	}

	private BigDecimal calculateExtras(int adults, int children, long nights, boolean breakfast, boolean parking,
			boolean transfer) {
		BigDecimal extras = BigDecimal.ZERO;
		if (breakfast)
			extras = extras.add(new BigDecimal(12 * (adults + children) * nights));
		if (parking)
			extras = extras.add(new BigDecimal(8 * nights));
		if (transfer)
			extras = extras.add(new BigDecimal("45"));
		return extras;
	}

	private BigDecimal calculateDiscount(BigDecimal subtotal, BigDecimal roomAmount, long nights, boolean vip,
			String promoCode) {
		BigDecimal discount = BigDecimal.ZERO;
		if (vip)
			discount = discount.add(subtotal.multiply(new BigDecimal("0.10")));
		if ("SUMMER10".equalsIgnoreCase(promoCode))
			discount = discount.add(roomAmount.multiply(new BigDecimal("0.10")));
		if (nights >= 7)
			discount = discount.add(roomAmount.multiply(new BigDecimal("0.07")));
		return discount;
	}
}
