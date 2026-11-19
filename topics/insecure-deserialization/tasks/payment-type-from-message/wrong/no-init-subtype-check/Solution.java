import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;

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
 * into a Payment: "type" picks the class, every other key calls its setter.
 */
final class PaymentDecoder {

    private PaymentDecoder() {
    }

    static Payment decode(Map<String, String> message) throws DecodeException {
        String type = message.get("type");
        if (type == null) {
            throw new DecodeException("no type", null);
        }
        try {
            Class<?> cls = Class.forName(type, false, PaymentDecoder.class.getClassLoader());
            if (!Payment.class.isAssignableFrom(cls)) {
                throw new DecodeException("not a payment: " + type, null);
            }
            Object payment = cls.getDeclaredConstructor().newInstance();
            for (Map.Entry<String, String> field : message.entrySet()) {
                if (field.getKey().equals("type")) {
                    continue;
                }
                Method setter = cls.getMethod(setterName(field.getKey()), String.class);
                setter.invoke(payment, field.getValue());
            }
            return (Payment) payment;
        } catch (ReflectiveOperationException | ClassCastException e) {
            throw new DecodeException("cannot decode a payment of type " + type, e);
        }
    }

    private static String setterName(String property) {
        return "set" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
    }
}
