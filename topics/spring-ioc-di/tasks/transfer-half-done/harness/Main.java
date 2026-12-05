import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import taskkit.TaskApp;
import visual.TestKit;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Hidden tests: the learner's classes wired as a Spring application, called through MockMvc over H2. */
public class Main {

    private static JdbcTemplate jdbc;
    private static MockMvc mvc;

    public static void main(String[] args) {
        TaskApp app = TaskApp.start("transfers",
                "create table accounts (id bigint primary key, balance_cents bigint not null)",
                Account.class, AccountRepository.class, Posting.class, TransferMetrics.class,
                TransferService.class, TransferController.class);
        jdbc = app.jdbc();
        mvc = app.mvc();

        TestKit.run(5000,
                TestKit.test("a transfer of 300 from account 1 to account 2 moves the money",
                        List.of(200, 700L, 800L), () -> {
                            reset();
                            int status = transfer(1, 2, 300);
                            return List.of(status, balance(1), balance(2));
                        }),
                TestKit.test("a transfer to an account that does not exist answers 404 and leaves the sender's balance alone",
                        List.of(404, 1000L), () -> {
                            reset();
                            int status = transfer(1, 99, 300);
                            return List.of(status, balance(1));
                        }),
                TestKit.test("two failed transfers in a row still leave both balances untouched",
                        List.of(1000L, 500L), () -> {
                            reset();
                            transfer(1, 99, 100);
                            transfer(2, 98, 100);
                            return List.of(balance(1), balance(2));
                        }),
                TestKit.test("GET /metrics/transfers grows by 2 after two completed transfers", 2, () -> {
                    reset();
                    int before = completed();
                    transfer(1, 2, 100);
                    transfer(2, 1, 50);
                    return completed() - before;
                }),
                TestKit.test("a failed transfer is not counted as completed", 0, () -> {
                    reset();
                    int before = completed();
                    transfer(1, 99, 100);
                    return completed() - before;
                })
        );
    }

    private static void reset() {
        jdbc.update("delete from accounts");
        jdbc.update("insert into accounts values (1, 1000), (2, 500)");
    }

    private static int transfer(long from, long to, long cents) throws Exception {
        String body = "{\"from\":" + from + ",\"to\":" + to + ",\"amountCents\":" + cents + "}";
        return mvc.perform(post("/transfers").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getStatus();
    }

    private static long balance(long id) {
        return jdbc.queryForObject("select balance_cents from accounts where id = ?", Long.class, id);
    }

    private static int completed() throws Exception {
        return Integer.parseInt(mvc.perform(get("/metrics/transfers")).andReturn().getResponse().getContentAsString());
    }
}
