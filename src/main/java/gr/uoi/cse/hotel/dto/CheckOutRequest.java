package gr.uoi.cse.hotel.dto;

import java.math.BigDecimal;

public record CheckOutRequest(
		BigDecimal minibar,
		BigDecimal damages,
		BigDecimal lateFee,
		String paymentMethod,
		String paymentReference,
		String actor,
		Boolean emailInvoice) {

	// added defaults for the values that used to come from controller @RequestParam defaults
	public CheckOutRequest {
		if (minibar == null)
			minibar = BigDecimal.ZERO;
		if (damages == null)
			damages = BigDecimal.ZERO;
		if (lateFee == null)
			lateFee = BigDecimal.ZERO;
		if (paymentMethod == null)
			paymentMethod = "CARD";
		if (actor == null)
			actor = "reception";
		if (emailInvoice == null)
			emailInvoice = true;
	}
}
