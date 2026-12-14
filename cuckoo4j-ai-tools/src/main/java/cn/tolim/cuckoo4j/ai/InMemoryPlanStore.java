package cn.tolim.cuckoo4j.ai;

import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Bounded, thread-safe in-memory {@link PlanStore}.
 *
 * <p>Entries expire after fifteen minutes by default and the oldest entry is evicted when the
 * default capacity of 1024 plans is exceeded. Expiry is evaluated lazily on access, which avoids a
 * background thread. The store is process-local; deployments with multiple application instances
 * that need cross-instance approval handoff should supply a shared {@link PlanStore}
 * implementation.</p>
 */
public final class InMemoryPlanStore implements PlanStore {

    /** Default time-to-live for a stored plan. */
    public static final Duration DEFAULT_TTL = Duration.ofMinutes(15);

    /** Default maximum number of stored plans. */
    public static final int DEFAULT_MAX_ENTRIES = 1024;

    private final Duration ttl;
    private final int maxEntries;
    private final Clock clock;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    /**
     * Creates a store with the default TTL, capacity and system clock.
     */
    public InMemoryPlanStore() {
        this(DEFAULT_TTL, DEFAULT_MAX_ENTRIES, Clock.systemUTC());
    }

    /**
     * Creates a store with explicit bounds.
     *
     * @param ttl        plan lifetime, must be positive
     * @param maxEntries maximum retained plans, must be positive
     * @param clock      clock used for expiry checks
     */
    public InMemoryPlanStore(Duration ttl, int maxEntries, Clock clock) {
        this.ttl = Objects.requireNonNull(ttl, "ttl");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("ttl must be positive");
        }
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive");
        }
        this.maxEntries = maxEntries;
    }

    @Override
    public synchronized void save(GenerationPlan plan, ToolOutputDetail detail) {
        Objects.requireNonNull(plan, "plan");
        purgeExpired(clock.instant());
        entries.put(plan.planId(), new Entry(plan, detail, clock.instant()));
        evictOverflow();
    }

    @Override
    public synchronized Optional<Entry> get(String planId) {
        if (planId == null || planId.isBlank()) {
            return Optional.empty();
        }
        purgeExpired(clock.instant());
        return Optional.ofNullable(entries.get(planId));
    }

    @Override
    public synchronized void remove(String planId) {
        if (planId != null) {
            entries.remove(planId);
        }
    }

    /**
     * Returns the current number of retained plans.
     *
     * @return entry count after lazy expiry
     */
    public synchronized int size() {
        purgeExpired(clock.instant());
        return entries.size();
    }

    private void purgeExpired(Instant now) {
        Iterator<Map.Entry<String, Entry>> iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next().getValue();
            if (!entry.createdAt().plus(ttl).isAfter(now)) {
                iterator.remove();
            }
        }
    }

    private void evictOverflow() {
        while (entries.size() > maxEntries) {
            Iterator<Map.Entry<String, Entry>> iterator = entries.entrySet().iterator();
            if (!iterator.hasNext()) {
                return;
            }
            iterator.next();
            iterator.remove();
        }
    }
}
