package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.model.HotelEvent;
import gr.uoi.cse.hotel.repository.EventRepository;

import java.time.LocalDateTime;
import java.util.List;

// Service that records hotel events
public class EventRecorder {

	private final EventRepository events;

	public EventRecorder(EventRepository events) {
		this.events = events;
	}

	public void record(String entityType, Long entityId, String action, String actor, String details) {
		events.save(new HotelEvent(entityType, entityId, action, actor, details, LocalDateTime.now()));
	}

	public List<HotelEvent> recent() {
		return events.findTop100ByOrderByOccurredAtDesc();
	}
}
