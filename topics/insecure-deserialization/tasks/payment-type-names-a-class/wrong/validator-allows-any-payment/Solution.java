import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * How the shopper pays. The "type" property holds a name from this closed
 * table; JSON can never name a Java class.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = CardPayment.class, name = "card"),
        @JsonSubTypes.Type(value = SbpPayment.class, name = "sbp")})
interface Payment {
}

class CardPayment implements Payment {
    private String last4;

    public String getLast4() { return last4; }
    public void setLast4(String last4) { this.last4 = last4; }
}

class SbpPayment implements Payment {
    private String phone;

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
}

record PaymentRequest(String orderId, Payment method) {
}

/** What GET /payments/{orderId} shows. */
record PaymentView(String orderId, String kind, String detail) {
}

/** The payments table: one JSON payload per order. The billing service writes into it too. */
class PaymentRepository {
    private final JdbcTemplate jdbc;

    PaymentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void save(String orderId, String payload) {
        jdbc.update("insert into payments (order_id, payload) values (?, ?)", orderId, payload);
    }

    String payload(String orderId) {
        return jdbc.queryForObject("select payload from payments where order_id = ?", String.class, orderId);
    }
}

@RestController
@RequestMapping("/payments")
class PaymentController {
    /** Stored payloads carry their Java type; the validator lets only payments in. */
    private static final ObjectMapper STORE = JsonMapper.builder()
            .activateDefaultTyping(BasicPolymorphicTypeValidator.builder().allowIfSubType(Payment.class).build(),
                    ObjectMapper.DefaultTyping.NON_FINAL)
            .build();

    private final PaymentRepository payments;

    PaymentController(PaymentRepository payments) {
        this.payments = payments;
    }

    @PostMapping
    void pay(@RequestBody PaymentRequest request) throws JsonProcessingException {
        payments.save(request.orderId(), STORE.writerFor(Object.class).writeValueAsString(request.method()));
    }

    @GetMapping("/{orderId}")
    PaymentView show(@PathVariable String orderId) throws JsonProcessingException {
        Object stored = STORE.readValue(payments.payload(orderId), Object.class);
        if (stored instanceof CardPayment card) {
            return new PaymentView(orderId, "card", card.getLast4());
        }
        if (stored instanceof SbpPayment sbp) {
            return new PaymentView(orderId, "sbp", sbp.getPhone());
        }
        throw new IllegalStateException("unknown payment in order " + orderId);
    }
}
