import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.NoSuchElementException;

/** A row of the gift_cards table. Status is ACTIVE, BLOCKED (fraud check) or CLOSED. */
@Entity
@Table(name = "gift_cards")
@Getter
@Setter
class GiftCard {
    @Id
    private String code;
    private long balanceCents;
    private String status;
}

interface GiftCardRepository extends JpaRepository<GiftCard, String> {
}

/** Lookups shared by the card operations. */
final class Cards {
    private Cards() {
    }

    /** The card, which must exist and be ACTIVE. */
    static GiftCard active(GiftCardRepository cards, String code) {
        GiftCard card = cards.findById(code).orElseThrow(() -> new NoSuchElementException("no card " + code));
        if (!"ACTIVE".equals(card.getStatus())) {
            throw new IllegalStateException("card " + code + " is " + card.getStatus());
        }
        return card;
    }
}

@Service
@RequiredArgsConstructor
class CardService {
    private final GiftCardRepository cards;

    /** Moves money between two active cards: both balances change, or neither does. */
    @Transactional
    public void transfer(String from, String to, long amountCents) {
        if (amountCents <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        move(from, to, amountCents);
    }

    private void move(String from, String to, long amountCents) {
        GiftCard source = Cards.active(cards, from);
        if (source.getBalanceCents() < amountCents) {
            throw new IllegalStateException("card " + from + " has not enough money");
        }
        source.setBalanceCents(source.getBalanceCents() - amountCents);
        cards.save(source);

        GiftCard target = Cards.active(cards, to);
        target.setBalanceCents(target.getBalanceCents() + amountCents);
        cards.save(target);
    }

    /** Closes an active card and returns the balance paid out to the customer. */
    @Transactional
    public long close(String code) {
        GiftCard card = Cards.active(cards, code);
        long payout = card.getBalanceCents();
        card.setBalanceCents(0);
        card.setStatus("CLOSED");
        return payout;
    }
}

/** Merges one card into another: the target gets the balance, the source is closed. */
@Component
@RequiredArgsConstructor
class CardMerger {
    private final GiftCardRepository cards;

    @Transactional
    public void merge(String from, String into) {
        GiftCard target = Cards.active(cards, into);
        GiftCard source = cards.findById(from).orElseThrow(() -> new NoSuchElementException("no card " + from));
        target.setBalanceCents(target.getBalanceCents() + source.getBalanceCents());
        cards.save(target);

        closeSource(source);
    }

    private void closeSource(GiftCard source) {
        if (!"ACTIVE".equals(source.getStatus())) {
            throw new IllegalStateException("card " + source.getCode() + " is " + source.getStatus());
        }
        source.setBalanceCents(0);
        source.setStatus("CLOSED");
        cards.save(source);
    }
}

record TransferRequest(String from, String to, long amountCents) {
}

record MergeRequest(String from, String into) {
}

record Payout(long payoutCents) {
}

@RestController
@RequestMapping("/cards")
class CardController {
    private final CardService service;
    private final CardMerger merger;

    CardController(CardService service, GiftCardRepository cards) {
        this.service = service;
        this.merger = new CardMerger(cards);
    }

    @PostMapping("/transfer")
    ResponseEntity<Void> transfer(@RequestBody TransferRequest request) {
        service.transfer(request.from(), request.to(), request.amountCents());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{code}/close")
    Payout close(@PathVariable String code) {
        return new Payout(service.close(code));
    }

    @PostMapping("/merge")
    ResponseEntity<Void> merge(@RequestBody MergeRequest request) {
        merger.merge(request.from(), request.into());
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<String> notFound(NoSuchElementException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<String> conflict(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<String> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(e.getMessage());
    }
}
