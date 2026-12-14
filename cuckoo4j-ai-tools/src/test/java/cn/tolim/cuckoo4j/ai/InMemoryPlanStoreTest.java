package cn.tolim.cuckoo4j.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryPlanStoreTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void expiresPlansAndBoundsCapacity() throws Exception {
        MutableClock clock = new MutableClock();
        InMemoryPlanStore store = new InMemoryPlanStore(
                Duration.ofMinutes(5), 1, clock);
        CuckooMediaOperations operations = new CuckooMediaOperations(
                TestMedia.planner(),
                new TestMedia.FakePipeline(TestMedia.planner(), java.nio.file.Path.of("build/tmp")),
                CostApprovalPolicy.allowAll(), ReferenceAccessPolicy.allowAll(), store);

        String first = JSON.readTree(operations.planImage("First poster", 1, "1:1"))
                .path("planId").asText();
        String second = JSON.readTree(operations.planImage("Second poster", 1, "1:1"))
                .path("planId").asText();

        assertEquals(1, store.size());
        assertTrue(store.get(first).isEmpty());
        assertTrue(store.get(second).isPresent());

        clock.advance(Duration.ofMinutes(5));
        assertTrue(store.get(second).isEmpty());
        assertEquals(0, store.size());
    }

    static final class MutableClock extends Clock {

        private Instant instant = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
