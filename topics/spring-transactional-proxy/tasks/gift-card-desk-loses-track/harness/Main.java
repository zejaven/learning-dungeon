import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import taskkit.TaskApp;
import visual.TestKit;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Hidden tests: the gift card endpoints through MockMvc over an in-memory H2 gift_cards table. */
public class Main {

    private static JdbcTemplate jdbc;
    private static MockMvc mvc;

    public static void main(String[] args) {
        TaskApp app = TaskApp.start("gift-cards",
                "create table gift_cards (code varchar(20) primary key, balance_cents bigint not null, "
                        + "status varchar(10) not null)",
                GiftCard.class, GiftCardRepository.class, CardService.class, CardMerger.class,
                CardController.class);
        jdbc = app.jdbc();
        mvc = app.mvc();

        TestKit.run(5000,
                TestKit.test("a transfer between two active cards moves the money (status, ann, bob)",
                        List.of(204, 700, 800), () -> {
                            reset();
                            return List.of(transfer("ann", "bob", 300), balance("ann"), balance("bob"));
                        }),
                TestKit.test("a transfer to an unknown card answers 404 and leaves the source as it was",
                        List.of(404, 1000), () -> {
                            reset();
                            return List.of(transfer("ann", "nobody", 300), balance("ann"));
                        }),
                TestKit.test("a transfer to a blocked card answers 409 and moves nothing (status, ann, eve)",
                        List.of(409, 1000, 400), () -> {
                            reset();
                            return List.of(transfer("ann", "eve", 300), balance("ann"), balance("eve"));
                        }),
                TestKit.test("closing a card pays out its balance and closes it (status, body, balance, card status)",
                        List.of(200, "{\"payoutCents\":1000}", 0, "CLOSED"), () -> {
                            reset();
                            MockHttpServletResponse r;
                            try {
                                r = mvc.perform(post("/cards/ann/close")).andReturn().getResponse();
                            } catch (Exception e) {
                                return List.of(call("/cards/ann/close", null));
                            }
                            return List.of(r.getStatus(), r.getContentAsString(), balance("ann"), status("ann"));
                        }),
                TestKit.test("closing a card twice: the second close answers 409", List.of(200, 409), () -> {
                    reset();
                    return List.of(call("/cards/bob/close", null), call("/cards/bob/close", null));
                }),
                TestKit.test("merging an active card adds its balance and closes it (status, bob, ann, ann status)",
                        List.of(204, 1500, 0, "CLOSED"), () -> {
                            reset();
                            return List.of(merge("ann", "bob"), balance("bob"), balance("ann"), status("ann"));
                        }),
                TestKit.test("merging a blocked card answers 409 and leaves both cards as they were (status, bob, eve)",
                        List.of(409, 500, 400), () -> {
                            reset();
                            return List.of(merge("eve", "bob"), balance("bob"), balance("eve"));
                        }),
                TestKit.test("merging into an unknown card answers 404 and leaves the source as it was",
                        List.of(404, 1000, "ACTIVE"), () -> {
                            reset();
                            return List.of(merge("ann", "nobody"), balance("ann"), status("ann"));
                        })
        );
    }

    private static void reset() {
        jdbc.update("delete from gift_cards");
        jdbc.update("insert into gift_cards values ('ann', 1000, 'ACTIVE'), ('bob', 500, 'ACTIVE'), "
                + "('eve', 400, 'BLOCKED')");
    }

    private static Object transfer(String from, String to, long amount) {
        return call("/cards/transfer",
                "{\"from\":\"" + from + "\",\"to\":\"" + to + "\",\"amountCents\":" + amount + "}");
    }

    private static Object merge(String from, String into) {
        return call("/cards/merge", "{\"from\":\"" + from + "\",\"into\":\"" + into + "\"}");
    }

    /** POSTs and returns the status, or the exception that escaped the controller. */
    private static Object call(String url, String json) {
        try {
            var request = post(url);
            if (json != null) {
                request = request.contentType(MediaType.APPLICATION_JSON).content(json);
            }
            return mvc.perform(request).andReturn().getResponse().getStatus();
        } catch (Exception e) {
            Throwable cause = e;
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            return "threw " + cause.getClass().getSimpleName();
        }
    }

    private static int balance(String code) {
        return jdbc.queryForObject("select balance_cents from gift_cards where code = ?", Integer.class, code);
    }

    private static String status(String code) {
        return jdbc.queryForObject("select status from gift_cards where code = ?", String.class, code);
    }
}
