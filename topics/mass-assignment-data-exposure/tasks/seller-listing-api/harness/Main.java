import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import visual.TestKit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Hidden tests: JSON and form requests through the real Spring MVC stack, over an in-memory H2 listings table. */
public class Main {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static JdbcTemplate jdbc;
    private static MockMvc mvc;

    public static void main(String[] args) {
        jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:seller-listings;DB_CLOSE_DELAY=-1"));
        jdbc.execute("create table listings (id bigint auto_increment primary key, seller_id bigint,"
                + " title varchar(100), price_cents bigint, status varchar(20), featured boolean,"
                + " commission_percent int, risk_score int, moderation_note varchar(200))");
        ListingRepository repository = new ListingRepository(jdbc);
        mvc = MockMvcBuilders.standaloneSetup(
                new ListingApiController(repository), new DashboardController(repository)).build();

        TestKit.run(5000,
                TestKit.test("a seller creates a draft at the standard commission",
                        List.of(201, 7L, 2500L, "DRAFT", false, 12), () -> {
                            reset();
                            int status = create("{\"title\":\"Desk lamp\",\"priceCents\":2500}").getStatus();
                            return List.of(status, number("Desk lamp", "seller_id"), number("Desk lamp", "price_cents"),
                                    text("Desk lamp", "status"), flag("Desk lamp", "featured"),
                                    number("Desk lamp", "commission_percent").intValue());
                        }),
                TestKit.test("status and featured sent on create are ignored", List.of("DRAFT", false), () -> {
                    reset();
                    create("{\"title\":\"Desk lamp\",\"priceCents\":2500,\"status\":\"PUBLISHED\",\"featured\":true}");
                    return List.of(text("Desk lamp", "status"), flag("Desk lamp", "featured"));
                }),
                TestKit.test("a commissionPercent sent on create is ignored", 12L, () -> {
                    reset();
                    create("{\"title\":\"Desk lamp\",\"priceCents\":2500,\"commissionPercent\":0}");
                    return number("Desk lamp", "commission_percent");
                }),
                TestKit.test("an id sent on create adds a listing instead of replacing listing 1 of seller 8",
                        List.of("Road bike", 8L, 4), () -> {
                            reset();
                            create("{\"id\":1,\"title\":\"Desk lamp\",\"priceCents\":2500}");
                            return List.of(byId(1, "title", String.class), byId(1, "seller_id", Long.class),
                                    jdbc.queryForObject("select count(*) from listings", Integer.class));
                        }),
                TestKit.test("a seller's own listing shows only id, title, priceCents, status and featured",
                        List.of("featured", "id", "priceCents", "status", "title"), () -> {
                            reset();
                            return fieldNames(mvc.perform(get("/sellers/7/listings/2")).andReturn().getResponse());
                        }),
                TestKit.test("the storefront lists the two published listings with only id, title and priceCents",
                        List.of(2, List.of("id", "priceCents", "title")), () -> {
                            reset();
                            return storefront(mvc.perform(get("/listings")).andReturn().getResponse());
                        }),
                TestKit.test("the dashboard form changes the title and the price",
                        List.of(200, "Reading lamp", 1900L), () -> {
                            reset();
                            int status = edit(2, "title", "Reading lamp", "priceCents", "1900").getStatus();
                            return List.of(status, byId(2, "title", String.class), byId(2, "price_cents", Long.class));
                        }),
                TestKit.test("a form with only the price keeps the title", "Old lamp", () -> {
                    reset();
                    edit(2, "priceCents", "1900");
                    return byId(2, "title", String.class);
                }),
                TestKit.test("featured=true in the dashboard form is ignored", false, () -> {
                    reset();
                    edit(2, "title", "Old lamp", "featured", "true");
                    return byId(2, "featured", Boolean.class);
                }),
                TestKit.test("sellerId=8 in the dashboard form does not hand the listing to seller 8", 7L, () -> {
                    reset();
                    edit(2, "title", "Old lamp", "sellerId", "8");
                    return byId(2, "seller_id", Long.class);
                }),
                TestKit.test("status=PUBLISHED in the dashboard form is ignored", "DRAFT", () -> {
                    reset();
                    edit(2, "title", "Old lamp", "status", "PUBLISHED");
                    return byId(2, "status", String.class);
                })
        );
    }

    private static void reset() {
        jdbc.update("delete from listings");
        jdbc.update("alter table listings alter column id restart with 10");
        jdbc.update("insert into listings values (1, 8, 'Road bike', 40000, 'PUBLISHED', false, 10, 3, null)");
        jdbc.update("insert into listings values (2, 7, 'Old lamp', 1500, 'DRAFT', false, 12, 71,"
                + " 'same photos as a reported account')");
        jdbc.update("insert into listings values (3, 9, 'Chess set', 3000, 'PUBLISHED', true, 15, 5, null)");
    }

    /** Seller 7 creates a listing through the JSON API. */
    private static MockHttpServletResponse create(String body) throws Exception {
        return mvc.perform(post("/sellers/7/listings").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse();
    }

    /** Seller 7 submits the dashboard edit form of a listing as name/value pairs. */
    private static MockHttpServletResponse edit(long id, String... pairs) throws Exception {
        MockHttpServletRequestBuilder request = post("/sellers/7/listings/" + id + "/edit")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED);
        for (int i = 0; i < pairs.length; i += 2) {
            request.param(pairs[i], pairs[i + 1]);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private static String text(String title, String column) {
        List<String> values = jdbc.queryForList("select " + column + " from listings where title = ?",
                String.class, title);
        return values.isEmpty() ? "no listing titled " + title : values.get(0);
    }

    private static Long number(String title, String column) {
        List<Long> values = jdbc.queryForList("select " + column + " from listings where title = ?",
                Long.class, title);
        return values.isEmpty() ? -1L : values.get(0);
    }

    private static Boolean flag(String title, String column) {
        List<Boolean> values = jdbc.queryForList("select " + column + " from listings where title = ?",
                Boolean.class, title);
        return values.isEmpty() ? null : values.get(0);
    }

    private static <T> T byId(long id, String column, Class<T> type) {
        return jdbc.queryForObject("select " + column + " from listings where id = ?", type, id);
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

    /** How many listings the storefront returned, and every field name any of them carries, sorted. */
    private static List<Object> storefront(MockHttpServletResponse response) throws Exception {
        String body = response.getContentAsString();
        if (response.getStatus() != 200 || !body.startsWith("[")) {
            return List.of("status " + response.getStatus() + ": " + body);
        }
        List<?> items = JSON.readValue(body, List.class);
        TreeSet<String> names = new TreeSet<>();
        for (Object item : items) {
            ((Map<?, ?>) item).keySet().forEach(k -> names.add(String.valueOf(k)));
        }
        return List.of(items.size(), new ArrayList<>(names));
    }
}
