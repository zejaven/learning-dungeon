import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Thrown by the payment provider when it refuses the card. */
class CardDeclinedException extends RuntimeException {
    CardDeclinedException(String card) {
        super("card " + card + " was declined");
    }
}

/** The payment provider's client: the card "declined" is always refused, any other is charged. */
@Component
class PaymentGateway {
    public void charge(String card, long amountCents) {
        if ("declined".equals(card)) {
            throw new CardDeclinedException(card);
        }
    }
}

/** The mail provider's client. A sent message cannot be taken back. */
@Component
class Mailer {
    private final List<String> sent = new ArrayList<>();

    public synchronized void sendConfirmation(String customer, long showId) {
        sent.add(customer + " for show " + showId);
    }

    synchronized List<String> sent() {
        return List.copyOf(sent);
    }

    synchronized void clear() {
        sent.clear();
    }
}
