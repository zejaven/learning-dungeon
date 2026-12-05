import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import taskkit.TaskApp;
import visual.TestKit;

import java.time.LocalDate;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Hidden tests: the learner's beans plus a pinned Clock bean, wired as a Spring application and called through MockMvc. */
public class Main {

    private static final LocalDate WEDNESDAY = LocalDate.of(2026, 3, 4);
    private static final LocalDate SATURDAY = LocalDate.of(2026, 3, 7);

    private static final ObjectMapper JSON = new ObjectMapper();
    private static MockMvc mvc;
    private static StagingClock clock;

    public static void main(String[] args) {
        TaskApp app = TaskApp.start("quotes", null,
                StagingClock.class, StandardRate.class, ExpressRate.class, CouponBook.class,
                ReturnLabelService.class, QuoteService.class, QuoteController.class);
        mvc = app.mvc();
        clock = app.bean(StagingClock.class);

        TestKit.run(5000,
                TestKit.test("standard shipping of 2 kg on a Wednesday costs 700", 700L, () -> {
                    clock.setDate(WEDNESDAY);
                    return quote(2, "STANDARD", null);
                }),
                TestKit.test("express shipping of 2 kg on a Wednesday costs 1600", 1600L, () -> {
                    clock.setDate(WEDNESDAY);
                    return quote(2, "EXPRESS", null);
                }),
                TestKit.test("express shipping of 2 kg on a Saturday costs 1900 (weekend surcharge 300)", 1900L, () -> {
                    clock.setDate(SATURDAY);
                    return quote(2, "EXPRESS", null);
                }),
                TestKit.test("standard shipping on a Saturday has no weekend surcharge", 700L, () -> {
                    clock.setDate(SATURDAY);
                    return quote(2, "STANDARD", null);
                }),
                TestKit.test("WELCOME10 takes 10% off a standard quote", 630L, () -> {
                    clock.setDate(WEDNESDAY);
                    return quote(2, "STANDARD", "WELCOME10");
                }),
                TestKit.test("a customer without a coupon, right after one with WELCOME10, pays the full price",
                        List.of(630L, 700L), () -> {
                            clock.setDate(WEDNESDAY);
                            return List.of(quote(2, "STANDARD", "WELCOME10"), quote(2, "STANDARD", null));
                        }),
                TestKit.test("an unknown coupon, right after WELCOME10, gives no discount",
                        List.of(630L, 700L), () -> {
                            clock.setDate(WEDNESDAY);
                            return List.of(quote(2, "STANDARD", "WELCOME10"), quote(2, "STANDARD", "BOGUS"));
                        }),
                TestKit.test("a return label for 3 kg is still priced at the standard rate", "800", () -> {
                    clock.setDate(WEDNESDAY);
                    MockHttpServletResponse r = mvc.perform(get("/return-labels/price").param("weightKg", "3"))
                            .andReturn().getResponse();
                    return r.getContentAsString();
                })
        );
    }

    private static Object quote(int weightKg, String speed, String coupon) throws Exception {
        String body = "{\"weightKg\":" + weightKg + ",\"speed\":\"" + speed + "\""
                + (coupon == null ? "" : ",\"coupon\":\"" + coupon + "\"") + "}";
        MockHttpServletResponse r = mvc.perform(post("/quotes").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse();
        if (r.getStatus() != 200) {
            return "status " + r.getStatus() + ": " + r.getContentAsString();
        }
        return JSON.readTree(r.getContentAsString()).path("priceCents").asLong();
    }
}
