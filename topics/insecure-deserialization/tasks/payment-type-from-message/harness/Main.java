import visual.TestKit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Hidden tests for the PaymentDecoder task. */
public class Main {

    /** What library code ran while a message was being decoded. */
    static final List<String> RAN = new ArrayList<>();

    public static void main(String[] args) {
        TestKit.run(
                TestKit.test("a card payment is decoded", "card *4242 1500",
                        () -> decode("type", "CardPayment", "amount", "1500", "last4", "4242")),
                TestKit.test("an SBP payment is decoded", "sbp +79990001122 700",
                        () -> decode("type", "SbpPayment", "phone", "+79990001122", "amount", "700")),
                TestKit.test("a message without a type is refused", "refused, ran: []",
                        () -> decode("amount", "1500", "last4", "4242")),
                TestKit.test("a class that is not a payment is refused before any of its code runs",
                        "refused, ran: []",
                        () -> decode("type", "ReportJob", "command", "calc")),
                TestKit.test("a class that implements Payment but is not one of ours is refused before its setters run",
                        "refused, ran: []",
                        () -> decode("type", "LegacyPayment", "dataSource", "ldap://attacker/x", "amount", "1"))
        );
    }

    private static String decode(String... keyValues) {
        RAN.clear();
        Map<String, String> message = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            message.put(keyValues[i], keyValues[i + 1]);
        }
        try {
            Payment payment = PaymentDecoder.decode(message);
            return RAN.isEmpty() ? payment.describe() : payment.describe() + ", ran: " + RAN;
        } catch (DecodeException e) {
            return "refused, ran: " + RAN;
        } catch (RuntimeException e) {
            return "crashed: " + e.getClass().getSimpleName() + ", ran: " + RAN;
        }
    }
}

/** A library class with a side effect in its static initializer. */
class ReportJob {
    static {
        Main.RAN.add("ReportJob.<clinit>");
    }

    public ReportJob() {
    }

    public void setCommand(String command) {
        Main.RAN.add("ReportJob.setCommand " + command);
    }
}

/** A library class that happens to implement Payment and looks up its setter's value. */
class LegacyPayment implements Payment {
    private long amount;

    public LegacyPayment() {
    }

    public void setDataSource(String url) {
        Main.RAN.add("LegacyPayment.setDataSource " + url);
    }

    public void setAmount(String value) {
        amount = Long.parseLong(value);
    }

    @Override
    public String describe() {
        return "legacy " + amount;
    }
}
