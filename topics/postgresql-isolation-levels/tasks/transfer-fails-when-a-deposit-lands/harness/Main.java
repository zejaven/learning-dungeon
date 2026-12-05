import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import taskkit.TaskApp;
import visual.TestKit;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Hidden tests: Spring MVC, Spring Data JPA and real transactions over H2. */
public class Main {
    private static JdbcTemplate jdbc;
    private static MockMvc mvc;
    private static DepositsDuringCheck fraud;

    public static void main(String[] args) {
        TaskApp app = TaskApp.start("transfers",
                "create table accounts (id bigint primary key, owner varchar(40), balance bigint)",
                Account.class, AccountRepository.class, DepositsDuringCheck.class,
                TransferService.class, TransferController.class);
        jdbc = app.jdbc();
        mvc = app.mvc();
        fraud = app.bean(DepositsDuringCheck.class);

        TestKit.run(5000,
                TestKit.test("a quiet transfer of 30 moves the money: status, balances, fraud checks",
                        List.of(200, 70L, 130L, 1), () -> transfer(30, 0)),
                TestKit.test("a deposit of 5 lands during the fraud check: the transfer still succeeds and the deposit is kept",
                        List.of(200, 75L, 130L, 2), () -> transfer(30, 1)),
                TestKit.test("deposits land during two fraud checks in a row: the third attempt succeeds",
                        List.of(200, 80L, 130L, 3), () -> transfer(30, 2)),
                TestKit.test("a transfer the account cannot cover is refused with 409 after a single fraud check",
                        List.of(409, 100L, 100L, 1), () -> transfer(500, 0)),
                TestKit.test("when every attempt collides, the service gives up after three and answers 503",
                        List.of(503, 115L, 100L, 3), () -> transfer(30, 5))
        );
    }

    /** Resets both accounts to 100, runs one transfer from 1 to 2, reports what happened. */
    private static List<Object> transfer(long amount, int depositsDuringChecks) {
        jdbc.update("delete from accounts");
        jdbc.update("insert into accounts values (1, 'Ann', 100), (2, 'Bob', 100)");
        fraud.depositDuringNextChecks(depositsDuringChecks);
        Object status;
        try {
            status = mvc.perform(post("/transfers").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"from\":1,\"to\":2,\"amount\":" + amount + "}"))
                    .andReturn().getResponse().getStatus();
        } catch (Exception e) {
            Throwable root = e;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            status = "unhandled " + root.getClass().getSimpleName();
        }
        return List.of(status, balance(1), balance(2), fraud.calls());
    }

    private static long balance(long id) {
        return jdbc.queryForObject("select balance from accounts where id = ?", Long.class, id);
    }
}
