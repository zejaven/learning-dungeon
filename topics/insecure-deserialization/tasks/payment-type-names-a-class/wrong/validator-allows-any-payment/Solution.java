import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;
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

@Getter
@Setter
class CardPayment implements Payment {
    private String last4;
}

@Getter
@Setter
class SbpPayment implements Payment {
    private String phone;
}

record PaymentRequest(String orderId, Payment method) {
}

/** What GET /payments/{orderId} shows. */
record PaymentView(String orderId, String kind, String detail) {
}

/** A row of the payments table: one JSON payload per order. The billing service writes into it too. */
@Entity
@Table(name = "payments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
class StoredPayment {
    @Id
    private String orderId;
    private String payload;
}

interface PaymentRepository extends JpaRepository<StoredPayment, String> {
}

@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
class PaymentController {
    /** Stored payloads carry their Java type; the validator lets only payments in. */
    private static final ObjectMapper STORE = JsonMapper.builder()
            .activateDefaultTyping(BasicPolymorphicTypeValidator.builder().allowIfSubType(Payment.class).build(),
                    ObjectMapper.DefaultTyping.NON_FINAL)
            .build();

    private final PaymentRepository payments;

    @PostMapping
    void pay(@RequestBody PaymentRequest request) throws JsonProcessingException {
        payments.save(new StoredPayment(request.orderId(), STORE.writerFor(Object.class).writeValueAsString(request.method())));
    }

    @GetMapping("/{orderId}")
    PaymentView show(@PathVariable String orderId) throws JsonProcessingException {
        Object stored = STORE.readValue(payments.findById(orderId).orElseThrow().getPayload(), Object.class);
        if (stored instanceof CardPayment card) {
            return new PaymentView(orderId, "card", card.getLast4());
        }
        if (stored instanceof SbpPayment sbp) {
            return new PaymentView(orderId, "sbp", sbp.getPhone());
        }
        throw new IllegalStateException("unknown payment in order " + orderId);
    }
}
