package iuh.fit.webpc.service;

import iuh.fit.webpc.service.ChatRateLimiter.Result;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChatRateLimiterTests {
    private static final class MovableClock extends Clock {
        private Instant now = Instant.parse("2026-12-01T08:00:00Z");

        void advance(Duration time) {
            now = now.plus(time);
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final MovableClock clock = new MovableClock();

    @Test
    void minuteWindowSlidesButDailyCountStays() {
        ChatRateLimiter limiter = new ChatRateLimiter(clock, 2, 3, 100, 100);
        assertThat(limiter.tryAcquire("ip", null)).isEqualTo(Result.OK);
        assertThat(limiter.tryAcquire("ip", null)).isEqualTo(Result.OK);
        assertThat(limiter.tryAcquire("ip", null)).isEqualTo(Result.IP_TOO_FAST);

        clock.advance(Duration.ofSeconds(60));
        assertThat(limiter.tryAcquire("ip", null)).isEqualTo(Result.OK);
        assertThat(limiter.tryAcquire("ip", null)).isEqualTo(Result.IP_DAILY);

        clock.advance(Duration.ofDays(1));
        assertThat(limiter.tryAcquire("ip", null)).isEqualTo(Result.OK);
    }

    @Test
    void rejectedQuestionDoesNotUseUpOtherLimits() {
        ChatRateLimiter limiter = new ChatRateLimiter(clock, 100, 100, 1, 2);
        assertThat(limiter.tryAcquire("a", "an")).isEqualTo(Result.OK);
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire("b", "an")).isEqualTo(Result.ACCOUNT_DAILY);
        }
        assertThat(limiter.tryAcquire("b", null)).isEqualTo(Result.OK);
        assertThat(limiter.tryAcquire("c", null)).isEqualTo(Result.SHOP_DAILY);
    }
}
