package cn.tolim.cuckoo4j.ai;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IdempotencyCacheTest {

    @Test
    void completedEntriesExpireAfterTtl() {
        AtomicLong now = new AtomicLong();
        IdempotencyCache cache = new IdempotencyCache(Duration.ofSeconds(10), 16, now::get);
        AtomicInteger calls = new AtomicInteger();

        String first = cache.execute("tool", "key-1", "fingerprint",
                () -> "result-" + calls.incrementAndGet());
        now.addAndGet(Duration.ofSeconds(11).toNanos());
        String second = cache.execute("tool", "key-1", "fingerprint",
                () -> "result-" + calls.incrementAndGet());

        assertEquals("result-1", first);
        assertEquals("result-2", second);
        assertEquals(2, calls.get());
    }
}
