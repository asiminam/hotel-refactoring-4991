package gr.uoi.cse.hotel.service;

import gr.uoi.cse.hotel.model.*;
import gr.uoi.cse.hotel.repository.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

// Service that handles payment operations
public class PaymentService {

	private final PaymentRepository payments;
	private final ReservationRepository reservations;
	private final EventRecorder recorder;
	private final GuestNotifier notifier;

	public PaymentService(PaymentRepository payments, ReservationRepository reservations, EventRecorder recorder,
			GuestNotifier notifier) {
		this.payments = payments;
		this.reservations = reservations;
		this.recorder = recorder;
		this.notifier = notifier;
	}

	public Payment recordPayment(Long id, BigDecimal amount, String method, String reference, String actor,
			boolean sendReceipt) {
		Reservation r = getReservation(id);
		Payment p = recordPaymentInternal(r, amount, method, reference, actor);
		if (sendReceipt)
			// replaced outbox.add with notifier.send
			notifier.send(r.getGuest().getEmail(), "Payment receipt",
					"Received EUR " + amount + " for " + r.getCode());
		return p;

	}

	Payment recordPaymentInternal(Reservation r, BigDecimal amount, String method, String reference, String actor) {
		if (amount == null || amount.signum() <= 0)
			throw new IllegalArgumentException("Payment amount must be positive");
		if (method == null || !List.of("CASH", "CARD", "BANK_TRANSFER").contains(method))
			throw new IllegalArgumentException("Invalid payment method");
		if (reference == null || reference.isBlank())
			throw new IllegalArgumentException("Payment reference is required");
		Payment p = payments.save(new Payment(r, amount, method, reference.trim(), LocalDateTime.now(), false));
		r.setPaidAmount(r.getPaidAmount().add(amount));
		r.setPaymentStatus(r.getPaidAmount().compareTo(r.getTotalAmount()) >= 0 ? PaymentStatus.PAID
				: PaymentStatus.PARTIALLY_PAID);
		if (r.getStatus() == ReservationStatus.PENDING)
			r.setStatus(ReservationStatus.CONFIRMED);
		reservations.save(r);

		// replaced event.save with recorder.record
		recorder.record("PAYMENT", p.getId(), "RECEIVED", actor,
				"reservation=" + r.getCode() + ", amount=" + amount);

		return p;

	}

	BigDecimal refundCancelledReservation(Reservation r, BigDecimal fee, boolean refund) {
		BigDecimal refundAmount = r.getPaidAmount().subtract(fee).max(BigDecimal.ZERO);
		if (refund && refundAmount.compareTo(BigDecimal.ZERO) > 0) {
			payments.save(new Payment(r, refundAmount.negate(), "REFUND", "CANCEL-" + r.getCode(), LocalDateTime.now(),
					true));
			r.setPaidAmount(r.getPaidAmount().subtract(refundAmount));
			r.setPaymentStatus(PaymentStatus.REFUNDED);
		}
		return refundAmount;
	}

	public List<Payment> payments(Long id) {
		return payments.findByReservationIdOrderByPaidAt(id);

	}

	private Reservation getReservation(Long id) {
		return reservations.findById(id).orElseThrow(() -> new IllegalArgumentException("Reservation not found"));

	}
}
