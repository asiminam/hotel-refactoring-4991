package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.model.Room;
import gr.uoi.cse.hotel.repository.RoomRepository;

import java.util.List;

// Service that manages room operations
public class RoomService {

	private final RoomRepository rooms;
	private final EventRecorder recorder;

	public RoomService(RoomRepository rooms, EventRecorder recorder) {
		this.rooms = rooms;
		this.recorder = recorder;
	}

	public List<Room> allRooms() {
		return rooms.findAll();

	}

	public List<Room> activeRooms() {
		return rooms.findByActiveTrueOrderByNumber();

	}

	public void markRoomClean(Long id, boolean inspected, String employee) {
		Room r = rooms.findById(id).orElseThrow(() -> new IllegalArgumentException("Room not found"));
		if (!inspected)
			throw new IllegalArgumentException("Room inspection is required");
		r.setClean(true);
		rooms.save(r);

		// replaced event.save with recorder.record
		recorder.record("ROOM", id, "CLEANED", employee, "room=" + r.getNumber());

	}
}
