import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import taskkit.TaskApp;
import visual.TestKit;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Hidden tests: form posts through the real Spring MVC data binding and Spring Data JPA, over an in-memory H2 customers table. */
public class Main {

    private static JdbcTemplate jdbc;
    private static MockMvc mvc;

    public static void main(String[] args) {
        // Built once, before the cases: the learner's entities, repository and
        // controllers wired as Spring Boot would wire them.
        TaskApp app = TaskApp.start("settings-form",
                "create table customers (id bigint primary key, display_name varchar(50), email varchar(100),"
                        + " email_verified boolean, street varchar(100), city varchar(50), plan varchar(20),"
                        + " credit_limit bigint)",
                Customer.class, CustomerRepository.class, SettingsController.class);
        jdbc = app.jdbc();
        mvc = app.mvc();

        TestKit.run(5000,
                TestKit.test("the form changes the display name, the street and the city",
                        List.of(200, "Al", "Storgata 5", "Oslo"), () -> {
                            reset();
                            int status = submit(1, "displayName", "Al", "email", "ann@example.com",
                                    "address.street", "Storgata 5", "address.city", "Oslo").getStatus();
                            return List.of(status, text(1, "display_name"), text(1, "street"), text(1, "city"));
                        }),
                TestKit.test("billing.creditLimit in the form leaves the credit limit at 500", 500L, () -> {
                    reset();
                    submit(1, "displayName", "Ann", "billing.creditLimit", "1000000");
                    return number(1, "credit_limit");
                }),
                TestKit.test("billing.plan in the form leaves the plan FREE", "FREE", () -> {
                    reset();
                    submit(1, "displayName", "Ann", "billing.plan", "ENTERPRISE");
                    return text(1, "plan");
                }),
                TestKit.test("emailVerified=true in the form does not verify Bob's address", false, () -> {
                    reset();
                    submit(2, "displayName", "Bob", "emailVerified", "true");
                    return flag(2, "email_verified");
                }),
                TestKit.test("a new email is stored and is no longer verified",
                        List.of("ann@other.example", false), () -> {
                            reset();
                            submit(1, "displayName", "Ann", "email", "ann@other.example");
                            return List.of(text(1, "email"), flag(1, "email_verified"));
                        }),
                TestKit.test("re-sending the unchanged email keeps it verified", true, () -> {
                    reset();
                    submit(1, "displayName", "Annie", "email", "ann@example.com",
                            "address.street", "Main 1", "address.city", "Bergen");
                    return flag(1, "email_verified");
                }),
                TestKit.test("a form with only the display name keeps the email and the address",
                        List.of("Annie", "ann@example.com", true, "Main 1", "Bergen"), () -> {
                            reset();
                            submit(1, "displayName", "Annie");
                            return List.of(text(1, "display_name"), text(1, "email"), flag(1, "email_verified"),
                                    text(1, "street"), text(1, "city"));
                        })
        );
    }

    private static void reset() {
        jdbc.update("delete from customers");
        jdbc.update("insert into customers values (1, 'Ann', 'ann@example.com', true, 'Main 1', 'Bergen', 'FREE', 500)");
        jdbc.update("insert into customers values (2, 'Bob', 'bob@example.com', false, 'Side 2', 'Oslo', 'FREE', 500)");
    }

    /** POSTs the settings form of a customer as application/x-www-form-urlencoded name/value pairs. */
    private static MockHttpServletResponse submit(long id, String... pairs) throws Exception {
        MockHttpServletRequestBuilder request = post("/customers/" + id + "/settings")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED);
        for (int i = 0; i < pairs.length; i += 2) {
            request.param(pairs[i], pairs[i + 1]);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private static String text(long id, String column) {
        return jdbc.queryForObject("select " + column + " from customers where id = ?", String.class, id);
    }

    private static Long number(long id, String column) {
        return jdbc.queryForObject("select " + column + " from customers where id = ?", Long.class, id);
    }

    private static Boolean flag(long id, String column) {
        return jdbc.queryForObject("select " + column + " from customers where id = ?", Boolean.class, id);
    }
}
