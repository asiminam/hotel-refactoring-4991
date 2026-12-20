package gr.uoi.cse.hotel.dto;

public record CheckInRequest(
		Integer actualAdults,
		Integer actualChildren,
		String documentNumber,
		Boolean roomInspected,
		String notes,
		String actor,
		Boolean sendWelcome) {

	// added defaults for the values that used to come from controller @RequestParam defaults
	public CheckInRequest {
		if (actualAdults == null)
			actualAdults = 0;
		if (actualChildren == null)
			actualChildren = 0;
		if (roomInspected == null)
			roomInspected = false;
		if (actor == null)
			actor = "reception";
		if (sendWelcome == null)
			sendWelcome = true;
	}
}
