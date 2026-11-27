package cn.tolim.cuckoo4j.spring;

import cn.tolim.cuckoo4j.media.WorkspaceJanitor;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Optional periodic workspace cleanup. It is enabled only when the developer configures a
 * cleanup interval; otherwise the {@link WorkspaceJanitor} bean is available for custom scheduling.
 */
public final class WorkspaceCleanupScheduler implements AutoCloseable {

    private final WorkspaceJanitor janitor;
    private final ScheduledExecutorService executor;

    public WorkspaceCleanupScheduler(WorkspaceJanitor janitor, Duration interval) {
        this.janitor = Objects.requireNonNull(janitor, "janitor");
        Objects.requireNonNull(interval, "interval");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("cleanup interval must be positive");
        }
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "cuckoo4j-workspace-cleanup");
            thread.setDaemon(true);
            return thread;
        });
        long millis = Math.max(1L, interval.toMillis());
        executor.scheduleWithFixedDelay(this::runCleanup, millis, millis, TimeUnit.MILLISECONDS);
    }

    private void runCleanup() {
        try {
            janitor.cleanup();
        } catch (RuntimeException ignored) {
            // Cleanup is best effort; the next interval retries.
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
