import java.lang.reflect.Method;
import java.util.Map;
import java.util.function.Supplier;

interface Payment {
    String describe();
}

class CardPayment implements Payment {
    private long amount;
    private String last4;

    public CardPayment() {
    }

    public void setAmount(String value) {
        amount = Long.parseLong(value);
    }

    public void setLast4(String value) {
        last4 = value;
    }

    @Override
    public String describe() {
        return "card *" + last4 + " " + amount;
    }
}

class SbpPayment implements Payment {
    private long amount;
    private String phone;

    public SbpPayment() {
    }

    public void setAmount(String value) {
        amount = Long.parseLong(value);
    }

    public void setPhone(String value) {
        phone = value;
    }

    @Override
    public String describe() {
        return "sbp " + phone + " " + amount;
    }
}

class DecodeException extends Exception {
    DecodeException(String message, Throwable cause) {
        super(message, cause);
    }
}

/**
 * Turns a parsed message such as
 * {"type": "CardPayment", "amount": "1500", "last4": "4242"}
 * into a Payment. "type" is a name looked up in a closed table: the message
 * never gets to name a class, so nothing outside the table is ever loaded.
 */
final class PaymentDecoder {

    private static final Map<String, Supplier<Payment>> TYPES = Map.of(
            "CardPayment", CardPayment::new,
            "SbpPayment", SbpPayment::new);

    private PaymentDecoder() {
    }

    static Payment decode(Map<String, String> message) throws DecodeException {
        String type = message.get("type");
        Supplier<Payment> factory = type == null ? null : TYPES.get(type);
        if (factory == null) {
            throw new DecodeException("unknown payment type " + type, null);
        }
        Payment payment = factory.get();
        try {
            for (Map.Entry<String, String> field : message.entrySet()) {
                if (field.getKey().equals("type")) {
                    continue;
                }
                Method setter = payment.getClass().getMethod(setterName(field.getKey()), String.class);
                setter.invoke(payment, field.getValue());
            }
            return payment;
        } catch (ReflectiveOperationException e) {
            throw new DecodeException("cannot decode a payment of type " + type, e);
        }
    }

    private static String setterName(String property) {
        return "set" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
    }
}
