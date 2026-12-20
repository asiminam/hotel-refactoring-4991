package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.dto.GuestDetails;

import java.util.ArrayList;
import java.util.List;

// Service that validates guest details before creation or update
public class GuestValidator {

	public List<String> validate(GuestDetails details) {
		return validate(details, false);
	}

	public List<String> validate(GuestDetails details, boolean emailAlreadyRegistered) {
		List<String> errors = new ArrayList<>();

		if (details.firstName() == null || details.firstName().trim().length() < 2)
			errors.add("First name must contain at least 2 characters");
		if (details.lastName() == null || details.lastName().trim().length() < 2)
			errors.add("Last name must contain at least 2 characters");
		if (details.email() == null || !details.email().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))
			errors.add("Valid email is required");
		if (emailAlreadyRegistered)
			errors.add("Email already registered");
		if (details.phone() != null && !details.phone().isBlank() && !details.phone().matches("[+0-9 ()-]{7,25}"))
			errors.add("Invalid phone");
		if (details.country() == null || details.country().isBlank())
			errors.add("Country is required");

		return errors;
	}
}
