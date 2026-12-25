package app.storage;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

public class MutableClock extends Clock {
    private Instant instant;
    private final ZoneId zone;

    public MutableClock(LocalDateTime initialDateTime) {
        this.zone = ZoneId.systemDefault();
        this.instant = initialDateTime.atZone(zone).toInstant();
    }

    public static MutableClock atNoonToday() {
        return new MutableClock(LocalDateTime.now().withHour(12).withMinute(0).withSecond(0).withNano(0));
    }

    public void set(LocalDateTime dateTime) {
        this.instant = dateTime.atZone(zone).toInstant();
    }

    public void advanceDays(long days) {
        this.instant = this.instant.plus(Duration.ofDays(days));
    }

    public void advanceHours(long hours) {
        this.instant = this.instant.plus(Duration.ofHours(hours));
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        MutableClock copy = new MutableClock(LocalDateTime.ofInstant(this.instant, zone));
        return copy;
    }

    @Override
    public Instant instant() {
        return instant;
    }
}
