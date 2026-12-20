package gr.uoi.cse.hotel.dto;


public record GuestDetails(
		String firstName,
		String lastName,
		String email,
		String phone,
		String country,
		String documentNumber,
		Boolean vip) {

	// added the default for an unchecked vip checkbox
	public GuestDetails {
		if (vip == null)
			vip = false;
	}
}
