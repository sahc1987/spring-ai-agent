package dev.saul.agent.common;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Counts hits per key inside a fixed time window. Used for chat rate limits and login lockout.
 */
// ponytail: in-memory, one app instance, resets on restart; move to Bucket4j + Redis if we ever run 2+ instances
public class FixedWindowCounter {

    private record Window(Instant start, int count) {}

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Duration length;
    private final Clock clock;

    public FixedWindowCounter(Duration length, Clock clock) {
        this.length = length;
        this.clock = clock;
    }

    /** Records one hit and returns the count in the current window, including this hit. */
    public int hit(String key) {
        Instant now = clock.instant();
        return windows.compute(
                        key, (k, w) -> isLive(w, now) ? new Window(w.start(), w.count() + 1) : new Window(now, 1))
                .count();
    }

    public int count(String key) {
        Window w = windows.get(key);
        return isLive(w, clock.instant()) ? w.count() : 0;
    }

    public void reset(String key) {
        windows.remove(key);
    }

    private boolean isLive(Window w, Instant now) {
        return w != null && now.isBefore(w.start().plus(length));
    }
}
