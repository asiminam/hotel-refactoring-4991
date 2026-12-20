package gr.uoi.cse.hotel.dto;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;

public record PriceQuoteRequest(
		Long roomId,
		@DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
		LocalDate checkIn,
		@DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
		LocalDate checkOut,
		Integer adults,
		Integer children,
		Boolean breakfast,
		Boolean parking,
		Boolean transfer,
		String promoCode,
		Boolean vip) {

	// added defaults for the values that used to come from @RequestParam defaults
	public PriceQuoteRequest {
		if (adults == null)
			adults = 1;
		if (children == null)
			children = 0;
		if (breakfast == null)
			breakfast = false;
		if (parking == null)
			parking = false;
		if (transfer == null)
			transfer = false;
		if (vip == null)
			vip = false;
	}
}
