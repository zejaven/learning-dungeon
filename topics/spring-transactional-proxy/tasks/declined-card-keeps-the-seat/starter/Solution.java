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

enum Outcome { CONFIRMED, DECLINED, SOLD_OUT }

/** Books one seat: take the seat, record the booking, confirm by mail, charge the card. */
@Service
@RequiredArgsConstructor
class BookingService {
    private final ShowRepository shows;
    private final BookingRepository bookings;
    private final PaymentGateway payments;
    private final Mailer mailer;

    @Transactional
    public Outcome book(long showId, String customer, String card) {
        Show show = shows.findById(showId).orElseThrow();
        if (show.getSeatsLeft() == 0) {
            return Outcome.SOLD_OUT;
        }
        show.setSeatsLeft(show.getSeatsLeft() - 1);

        Booking booking = new Booking();
        booking.setShowId(showId);
        booking.setCustomer(customer);
        bookings.save(booking);

        // the customer hears back at once, while the payment provider takes its time
        mailer.sendConfirmation(customer, showId);
        try {
            payments.charge(card, show.getPriceCents());
        } catch (CardDeclinedException e) {
            return Outcome.DECLINED;
        }
        return Outcome.CONFIRMED;
    }
}

@RestController
@RequiredArgsConstructor
class BookingController {
    private final BookingService service;

    @PostMapping("/bookings")
    ResponseEntity<Void> book(@RequestBody BookingRequest request) {
        Outcome outcome = service.book(request.showId(), request.customer(), request.card());
        return ResponseEntity.status(switch (outcome) {
            case CONFIRMED -> HttpStatus.CREATED;
            case DECLINED -> HttpStatus.PAYMENT_REQUIRED;
            case SOLD_OUT -> HttpStatus.CONFLICT;
        }).build();
    }

    /** The customer already holds a booking for this show. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Void> alreadyBooked() {
        return ResponseEntity.status(HttpStatus.CONFLICT).build();
    }
}
