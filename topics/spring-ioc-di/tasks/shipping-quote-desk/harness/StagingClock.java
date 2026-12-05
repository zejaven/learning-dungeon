import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** The application's Clock bean, set to a fixed date the way a staging environment pins it. */
public class StagingClock extends Clock {
    private volatile Instant now = Instant.parse("2026-03-04T10:00:00Z");

    public void setDate(LocalDate date) {
        now = date.atTime(10, 0).toInstant(ZoneOffset.UTC);
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public Instant instant() {
        return now;
    }
}
