package dev.opendrivedj;

import dev.opendrivedj.auto.SkipPress;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.opendrivedj.TestAssert.assertEquals;

public final class SkipPressTest {
    @Test
    public void testRunAll() {
        runAll();
    }
    private final List<String> got = new ArrayList<>();
    private final List<Object[]> timers = new ArrayList<>();
    private long now;
    private SkipPress p;

    private void reset() {
        got.clear();
        timers.clear();
        now = 1_000_000L;
        p = new SkipPress(new SkipPress.Out() {
            @Override
            public void shortPress(boolean next) {
                got.add(next ? "next" : "prev");
            }

            @Override
            public void longPress(boolean next) {
                got.add(next ? "LONG-next" : "LONG-prev");
            }

            @Override
            public void later(Runnable r, long ms) {
                timers.add(new Object[]{r, now + ms});
            }

            @Override
            public void cancel(Runnable r) {
                timers.removeIf(t -> t[0] == r);
            }
        });
    }

    private void advance(long ms) {
        now += ms;
        for (Object[] t : new ArrayList<>(timers)) {
            if ((long) t[1] <= now && timers.remove(t)) {
                ((Runnable) t[0]).run();
            }
        }
    }

    public static void runAll() {
        SkipPressTest t = new SkipPressTest();
        t.reset();
        t.p.onKey(true, SkipPress.DOWN, 0, false, t.now);
        t.advance(150);
        t.p.onKey(true, SkipPress.UP, 0, false, t.now);
        t.advance(1000);
        assertEquals(List.of("next"), t.got, "short press skips");

        t.reset();
        t.p.onKey(true, SkipPress.DOWN, 0, false, t.now);
        t.advance(500);
        t.p.onKey(true, SkipPress.DOWN, 1, true, t.now);
        t.advance(400);
        t.p.onKey(true, SkipPress.UP, 0, false, t.now);
        assertEquals(List.of("LONG-next"), t.got, "long press with repeats");

        t.reset();
        for (int i = 0; i < 3; i++) {
            t.p.onKey(i % 2 == 0, SkipPress.DOWN, 0, false, t.now);
            t.advance(500);
            t.p.onKey(i % 2 == 0, SkipPress.DOWN, 1, true, t.now);
            t.advance(300);
            t.p.onKey(i % 2 == 0, SkipPress.UP, 0, false, t.now);
            t.advance(2000);
        }
        t.p.onKey(true, SkipPress.DOWN, 0, false, t.now);
        t.advance(100);
        t.p.onKey(true, SkipPress.UP, 0, false, t.now);
        assertEquals(List.of("LONG-next", "LONG-prev", "LONG-next", "next"), t.got, "consecutive presses");

        t.reset();
        t.p.onKey(true, SkipPress.DOWN, 0, false, t.now);
        t.advance(500);
        t.p.onKey(true, SkipPress.DOWN, 1, true, t.now);
        t.advance(10_000);
        t.p.onKey(true, SkipPress.DOWN, 0, false, t.now);
        t.advance(100);
        t.p.onKey(true, SkipPress.UP, 0, false, t.now);
        assertEquals(List.of("LONG-next", "next"), t.got, "lost up does not block next");
    }
}
