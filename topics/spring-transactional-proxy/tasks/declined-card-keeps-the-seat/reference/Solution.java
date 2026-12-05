import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** A row of the shows table. */
@Entity
@Table(name = "shows")
@Getter
@Setter
class Show {
    @Id
    private Long id;
    private int seatsLeft;
    private long priceCents;
}

/** A row of the bookings table; one booking per customer and show. */
@Entity
@Table(name = "bookings")
@Getter
@Setter
class Booking {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE)
    private Long id;
    private Long showId;
    private String customer;
}

interface ShowRepository extends JpaRepository<Show, Long> {
}

interface BookingRepository extends JpaRepository<Booking, Long> {
}

record BookingRequest(long showId, String customer, String card) {
}

class SoldOutException extends RuntimeException {
    SoldOutException(long showId) {
        super("show " + showId + " is sold out");
    }
}

/** Books one seat: take the seat, record the booking, charge the card; all of it or none. */
@Service
@RequiredArgsConstructor
class BookingService {
    private final ShowRepository shows;
    private final BookingRepository bookings;
    private final PaymentGateway payments;

    /** Any exception leaves this method, so the proxy rolls the seat and the booking back. */
    @Transactional
    public void book(long showId, String customer, String card) {
        Show show = shows.findById(showId).orElseThrow();
        if (show.getSeatsLeft() == 0) {
            throw new SoldOutException(showId);
        }
        show.setSeatsLeft(show.getSeatsLeft() - 1);

        Booking booking = new Booking();
        booking.setShowId(showId);
        booking.setCustomer(customer);
        bookings.save(booking);

        payments.charge(card, show.getPriceCents());
    }
}

@RestController
@RequiredArgsConstructor
class BookingController {
    private final BookingService service;
    private final Mailer mailer;

    @PostMapping("/bookings")
    ResponseEntity<Void> book(@RequestBody BookingRequest request) {
        service.book(request.showId(), request.customer(), request.card());
        // the proxy has committed by now: the booking is durable, so the mail may go
        mailer.sendConfirmation(request.customer(), request.showId());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @ExceptionHandler(CardDeclinedException.class)
    ResponseEntity<Void> declined() {
        return ResponseEntity.status(HttpStatus.PAYMENT_REQUIRED).build();
    }

    /** Sold out, or the customer already holds a booking for this show (found at commit). */
    @ExceptionHandler({SoldOutException.class, DataIntegrityViolationException.class})
    ResponseEntity<Void> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).build();
    }
}
