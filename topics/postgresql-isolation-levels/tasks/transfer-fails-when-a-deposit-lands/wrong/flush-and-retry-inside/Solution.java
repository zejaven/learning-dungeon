import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A row of the accounts table. */
@Entity
@Table(name = "accounts")
@Getter
@Setter
class Account {
    @Id
    private Long id;
    private String owner;
    private long balance;
}

interface AccountRepository extends JpaRepository<Account, Long> {
}

/** The anti-fraud service. A remote call that takes a while; it is billed per call. */
interface FraudCheck {
    void verify(long fromId, long toId, long amount);
}

class InsufficientFundsException extends RuntimeException {
    InsufficientFundsException(long accountId) {
        super("account " + accountId + " cannot cover the transfer");
    }
}

record TransferRequest(long from, long to, long amount) {
}

@RequiredArgsConstructor
class TransferService {
    private static final int MAX_ATTEMPTS = 3;

    private final AccountRepository accounts;
    private final FraudCheck fraudCheck;

    /** Moves money between two accounts; both balances are read from one consistent snapshot. */
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public void transfer(long fromId, long toId, long amount) {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                Account from = accounts.findById(fromId).orElseThrow();
                Account to = accounts.findById(toId).orElseThrow();
                fraudCheck.verify(fromId, toId, amount);
                if (from.getBalance() < amount) {
                    throw new InsufficientFundsException(fromId);
                }
                from.setBalance(from.getBalance() - amount);
                to.setBalance(to.getBalance() + amount);
                accounts.saveAndFlush(from);
                accounts.saveAndFlush(to);
                return;
            } catch (ConcurrencyFailureException e) {
                // The flush happens here now, so a concurrent change is caught and retried.
                last = e;
            }
        }
        throw last;
    }
}

@RestController
@RequiredArgsConstructor
class TransferController {
    private final TransferService transfers;

    @PostMapping("/transfers")
    void transfer(@RequestBody TransferRequest request) {
        transfers.transfer(request.from(), request.to(), request.amount());
    }

    @ExceptionHandler(InsufficientFundsException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    void insufficientFunds() {
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    void tooBusy() {
    }
}
