package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.dto.GuestDetails;
import gr.uoi.cse.hotel.model.Guest;
import gr.uoi.cse.hotel.repository.GuestRepository;

import java.util.List;
import java.util.Optional;

// Service that manages guest operations
public class GuestService {

	private final GuestRepository guests;
	private final GuestValidator guestValidator = new GuestValidator();
	private final EventRecorder recorder;
	private final GuestNotifier notifier;

	public GuestService(GuestRepository guests, EventRecorder recorder, GuestNotifier notifier) {
		this.guests = guests;
		this.recorder = recorder;
		this.notifier = notifier;
	}

	// replaced guest-related parameters with the GuestDetails object
	public Guest createGuest(GuestDetails details, String actor, boolean sendWelcome) {

		// replaced the if statements with GuestValidator and kept the original email check order
		boolean emailAlreadyRegistered = details.email() != null
				&& guests.findByEmailIgnoreCase(details.email().trim()).isPresent();
		List<String> errors = guestValidator.validate(details, emailAlreadyRegistered);
		// replaced the if statement with throwIfInvalid
		throwIfInvalid(errors);

		// replaced the copied field assignments with applyGuestDetails
		Guest g = new Guest();
		applyGuestDetails(g, details);
		g = guests.save(g);

		// replaced event.save with recorder.record
		recorder.record("GUEST", g.getId(), "CREATED", actor, "email=" + g.getEmail() + ", vip=" + details.vip());

		if (sendWelcome)
			// replaced outbox.add with notifier.send
			notifier.send(g.getEmail(), "Welcome", "Welcome " + g.getFirstName());

		return g;

	}

	// replaced guest-related parameters with the GuestDetails object
	public Guest updateGuest(Long id, GuestDetails details, String actor, boolean sendNotice) {
		Guest g = getGuest(id);

		// replaced the if statements with GuestValidator and kept the original email check order
		Optional<Guest> old = details.email() == null ? Optional.empty()
				: guests.findByEmailIgnoreCase(details.email().trim());
		boolean emailAlreadyRegistered = old.isPresent() && !old.get().getId().equals(id);
		List<String> errors = guestValidator.validate(details, emailAlreadyRegistered);
		// replaced the if statement with throwIfInvalid
		throwIfInvalid(errors);

		String changes = g.getEmail() + "->" + details.email();
		// replaced the copied field assignments with applyGuestDetails
		applyGuestDetails(g, details);
		guests.save(g);

		// replaced event.save with recorder.record
		recorder.record("GUEST", id, "UPDATED", actor, changes);

		if (sendNotice)
			// replaced outbox.add with notifier.send
			notifier.send(g.getEmail(), "Profile updated", "Your guest profile was updated");

		return g;

	}

	public Guest getGuest(Long id) {
		return guests.findById(id).orElseThrow(() -> new IllegalArgumentException("Guest not found"));

	}

	public List<Guest> allGuests() {
		return guests.findAllByOrderByLastNameAscFirstNameAsc();

	}

	private String clean(String s) {
		return s == null || s.isBlank() ? null : s.trim();

	}

	private void applyGuestDetails(Guest g, GuestDetails details) {
		g.setFirstName(details.firstName().trim());
		g.setLastName(details.lastName().trim());
		g.setEmail(details.email().trim().toLowerCase());
		g.setPhone(clean(details.phone()));
		g.setCountry(details.country().trim());
		g.setDocumentNumber(clean(details.documentNumber()));
		g.setVip(details.vip());
	}

	// added throwIfInvalid method for GuestValidator errors
	private void throwIfInvalid(List<String> errors) {
		if (!errors.isEmpty())
			throw new IllegalArgumentException(String.join("; ", errors));
	}
}
