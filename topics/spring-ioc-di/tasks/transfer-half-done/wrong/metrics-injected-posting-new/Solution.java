import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicInteger;

/** A row of the accounts table. */
@Entity
@Table(name = "accounts")
@Getter
@Setter
class Account {
    @Id
    private Long id;
    private long balanceCents;
}

interface AccountRepository extends JpaRepository<Account, Long> {
}

/** Moves money between two accounts: both sides change, or neither does. */
@Component
@RequiredArgsConstructor
class Posting {
    private final AccountRepository accounts;

    @Transactional
    public void move(long from, long to, long amountCents) {
        Account source = find(from);
        source.setBalanceCents(source.getBalanceCents() - amountCents);
        accounts.save(source);

        Account target = find(to);
        target.setBalanceCents(target.getBalanceCents() + amountCents);
        accounts.save(target);
    }

    private Account find(long id) {
        return accounts.findById(id).orElseThrow(() -> new NoSuchElementException("no account " + id));
    }
}

/** Counts completed transfers for the monitoring endpoint. */
@Component
class TransferMetrics {
    private final AtomicInteger completed = new AtomicInteger();

    public void transferCompleted() {
        completed.incrementAndGet();
    }

    public int completed() {
        return completed.get();
    }
}

/** The transfer use case: post the money, then record that a transfer completed. */
@Service
class TransferService {
    private final Posting posting;
    private final TransferMetrics metrics;

    TransferService(AccountRepository accounts, TransferMetrics metrics) {
        this.posting = new Posting(accounts);
        this.metrics = metrics;
    }

    public void transfer(long from, long to, long amountCents) {
        posting.move(from, to, amountCents);
        metrics.transferCompleted();
    }
}

record TransferRequest(long from, long to, long amountCents) {
}

@RestController
@RequiredArgsConstructor
class TransferController {
    private final TransferService transfers;
    private final TransferMetrics metrics;

    @PostMapping("/transfers")
    ResponseEntity<Void> transfer(@RequestBody TransferRequest request) {
        transfers.transfer(request.from(), request.to(), request.amountCents());
        return ResponseEntity.ok().build();
    }

    @GetMapping("/metrics/transfers")
    int completed() {
        return metrics.completed();
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<String> notFound(NoSuchElementException e) {
        return ResponseEntity.status(404).body(e.getMessage());
    }
}
