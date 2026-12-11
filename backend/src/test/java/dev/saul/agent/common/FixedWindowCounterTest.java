package dev.saul.agent.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class FixedWindowCounterTest {

    static class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-15T12:00:00Z");

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @Test
    void countsWithinWindowAndResetsAfterIt() {
        var clock = new TestClock();
        var counter = new FixedWindowCounter(Duration.ofMinutes(1), clock);

        assertThat(counter.hit("ana")).isEqualTo(1);
        assertThat(counter.hit("ana")).isEqualTo(2);
        assertThat(counter.hit("luis")).isEqualTo(1);
        assertThat(counter.count("ana")).isEqualTo(2);

        clock.now = clock.now.plusSeconds(60);
        assertThat(counter.count("ana")).isZero();
        assertThat(counter.hit("ana")).isEqualTo(1);

        counter.reset("ana");
        assertThat(counter.count("ana")).isZero();
    }
}
