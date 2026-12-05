import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * The fraud check the tests plug in. While it "thinks", a deposit to the paying
 * account may be committed by another connection, as on a busy day.
 */
public class DepositsDuringCheck implements FraudCheck {
    private final JdbcTemplate jdbc;
    private int depositsLeft;
    private int calls;

    public DepositsDuringCheck(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    /** The next {@code count} checks each see a deposit of 5 committed to the paying account. */
    void depositDuringNextChecks(int count) {
        depositsLeft = count;
        calls = 0;
    }

    int calls() {
        return calls;
    }

    @Override
    public void verify(long fromId, long toId, long amount) {
        calls++;
        if (depositsLeft > 0) {
            depositsLeft--;
            Thread deposit = new Thread(() ->
                    jdbc.update("update accounts set balance = balance + 5 where id = ?", fromId));
            deposit.start();
            try {
                deposit.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
