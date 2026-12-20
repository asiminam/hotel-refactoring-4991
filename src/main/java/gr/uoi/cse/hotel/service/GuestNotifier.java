package gr.uoi.cse.hotel.service;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Holds the simulated email outbox. The previous code scattered outbox string
 * construction across many methods in HotelManager; this collaborator keeps the
 * message format in one place.
 */
public class GuestNotifier {

	private final List<String> outbox = new CopyOnWriteArrayList<>();

	public void send(String to, String subject, String body) {
		outbox.add("TO=" + to + "|SUBJECT=" + subject + "|BODY=" + body);
	}

	public List<String> messages() {
		return List.copyOf(outbox);
	}

	public void clear() {
		outbox.clear();
	}
}
