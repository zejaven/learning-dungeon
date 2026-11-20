import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import taskkit.TaskApp;
import visual.TestKit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

/** Hidden tests: the real Spring MVC and Spring Data JPA stack through MockMvc, over an in-memory H2 users table. */
public class Main {

    private static final String ANN_HASH = "$2a$10$annsStoredHash";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static JdbcTemplate jdbc;
    private static MockMvc mvc;

    public static void main(String[] args) {
        // Built once, before the cases: the learner's entity, repository and
        // controller wired as Spring Boot would wire them.
        TaskApp app = TaskApp.start("profiles",
                "create table users (id bigint primary key, email varchar(100), "
                        + "display_name varchar(50), role varchar(20), password_hash varchar(100))",
                User.class, UserRepository.class, ProfileController.class);
        jdbc = app.jdbc();
        mvc = app.mvc();

        TestKit.run(5000,
                TestKit.test("a PATCH with a new display name changes it", List.of(200, "Al"), () -> {
                    reset();
                    int status = patchAnn("{\"displayName\":\"Al\"}").getStatus();
                    return List.of(status, column("display_name"));
                }),
                TestKit.test("a PATCH that also sends \"role\":\"ADMIN\" leaves the role USER", "USER", () -> {
                    reset();
                    patchAnn("{\"displayName\":\"Al\",\"role\":\"ADMIN\"}");
                    return column("role");
                }),
                TestKit.test("a PATCH that sends a passwordHash leaves the stored hash alone", ANN_HASH, () -> {
                    reset();
                    patchAnn("{\"displayName\":\"Al\",\"passwordHash\":\"$2a$10$attackersOwnHash\"}");
                    return column("password_hash");
                }),
                TestKit.test("the PATCH response shows only id, email and displayName",
                        List.of("displayName", "email", "id"), () -> {
                            reset();
                            return fieldNames(patchAnn("{\"displayName\":\"Al\"}"));
                        }),
                TestKit.test("GET /users/1 shows only id, email and displayName",
                        List.of("displayName", "email", "id"), () -> {
                            reset();
                            return fieldNames(mvc.perform(get("/users/1")).andReturn().getResponse());
                        }),
                TestKit.test("an empty display name is refused with 400 and not stored", List.of(400, "Ann"), () -> {
                    reset();
                    int status = patchAnn("{\"displayName\":\"\"}").getStatus();
                    return List.of(status, column("display_name"));
                }),
                TestKit.test("an email that is not an address is refused with 400 and not stored",
                        List.of(400, "ann@example.com"), () -> {
                            reset();
                            int status = patchAnn("{\"email\":\"not-an-email\"}").getStatus();
                            return List.of(status, column("email"));
                        })
        );
    }

    private static void reset() {
        jdbc.update("delete from users");
        jdbc.update("insert into users values (1, 'ann@example.com', 'Ann', 'USER', ?)", ANN_HASH);
    }

    private static MockHttpServletResponse patchAnn(String body) throws Exception {
        return mvc.perform(patch("/users/1").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse();
    }

    private static String column(String name) {
        return jdbc.queryForObject("select " + name + " from users where id = 1", String.class);
    }

    /** The response body's top-level field names, sorted; or what came back instead of a JSON object. */
    private static List<String> fieldNames(MockHttpServletResponse response) throws Exception {
        String body = response.getContentAsString();
        if (response.getStatus() != 200 || !body.startsWith("{")) {
            return List.of("status " + response.getStatus() + ": " + body);
        }
        Map<?, ?> fields = JSON.readValue(body, Map.class);
        List<String> names = new ArrayList<>();
        fields.keySet().forEach(k -> names.add(String.valueOf(k)));
        names.sort(null);
        return names;
    }
}
