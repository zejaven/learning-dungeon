import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import taskkit.TaskApp;
import visual.TestKit;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Hidden tests: the booking endpoint through MockMvc over in-memory H2 shows and bookings tables. */
public class Main {

    private static JdbcTemplate jdbc;
    private static MockMvc mvc;
    private static Mailer mailer;

    public static void main(String[] args) {
        TaskApp app = TaskApp.start("bookings",
                "create table shows (id bigint primary key, seats_left int not null, price_cents bigint not null);"
                        + "create table bookings (id bigint primary key, show_id bigint not null, "
                        + "customer varchar(50) not null, unique (show_id, customer));"
                        + "create sequence bookings_seq start with 1 increment by 50",
                Show.class, Booking.class, ShowRepository.class, BookingRepository.class,
                PaymentGateway.class, Mailer.class, BookingService.class, BookingController.class);
        jdbc = app.jdbc();
        mvc = app.mvc();
        mailer = app.bean(Mailer.class);

        TestKit.run(5000,
                TestKit.test("a paid booking answers 201, takes a seat and is stored",
                        List.of(201, 4, 1), () -> {
                            reset(5);
                            return List.of(book("ann", "4242"), seatsLeft(), bookings());
                        }),
                TestKit.test("a paid booking sends one confirmation", List.of("ann for show 1"), () -> {
                    reset(5);
                    book("ann", "4242");
                    return mailer.sent();
                }),
                TestKit.test("a declined card answers 402", 402, () -> {
                    reset(5);
                    return book("ann", "declined");
                }),
                TestKit.test("a declined card leaves the seat free and no booking (seats, bookings)",
                        List.of(5, 0), () -> {
                            reset(5);
                            book("ann", "declined");
                            return List.of(seatsLeft(), bookings());
                        }),
                TestKit.test("a declined card sends no confirmation", List.of(), () -> {
                    reset(5);
                    book("ann", "declined");
                    return mailer.sent();
                }),
                TestKit.test("booking the same show twice: 201, then 409; one seat, one booking (statuses, seats, bookings)",
                        List.of(201, 409, 4, 1), () -> {
                            reset(5);
                            return List.of(book("ann", "4242"), book("ann", "4242"), seatsLeft(), bookings());
                        }),
                TestKit.test("booking the same show twice sends one confirmation", List.of("ann for show 1"), () -> {
                    reset(5);
                    book("ann", "4242");
                    book("ann", "4242");
                    return mailer.sent();
                }),
                TestKit.test("a sold-out show answers 409 and sends nothing", List.of(409, 0, List.of()), () -> {
                    reset(0);
                    return List.of(book("ann", "4242"), bookings(), mailer.sent());
                })
        );
    }

    private static void reset(int seats) {
        jdbc.update("delete from bookings");
        jdbc.update("delete from shows");
        jdbc.update("insert into shows values (1, ?, 2500)", seats);
        mailer.clear();
    }

    /** POSTs a booking for show 1; the status, or the exception that escaped the controller. */
    private static Object book(String customer, String card) {
        try {
            return mvc.perform(post("/bookings").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"showId\":1,\"customer\":\"" + customer + "\",\"card\":\"" + card + "\"}"))
                    .andReturn().getResponse().getStatus();
        } catch (Exception e) {
            Throwable cause = e;
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            return "threw " + cause.getClass().getSimpleName();
        }
    }

    private static int seatsLeft() {
        return jdbc.queryForObject("select seats_left from shows where id = 1", Integer.class);
    }

    private static int bookings() {
        return jdbc.queryForObject("select count(*) from bookings", Integer.class);
    }
}
