package cn.tolim.cuckoo4j.contract.provider;

import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.GenerationTask;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import cn.tolim.cuckoo4j.contract.generation.VideoGenerationRequest;

import java.time.Duration;

/**
 * Asynchronous video provider.
 */
public interface VideoProvider extends MediaProvider {

    GenerationTask submit(VideoGenerationRequest request);

    GenerationTask fetch(String taskId);

    /**
     * Polls a task until it reaches a terminal state, the timeout elapses or the current thread is
     * interrupted.
     */
    default GenerationTask await(String taskId, Duration timeout, Duration pollInterval) {
        if (timeout.isNegative() || pollInterval.isNegative() || pollInterval.isZero()) {
            throw new IllegalArgumentException("timeout must be non-negative and pollInterval positive");
        }
        long deadline = System.nanoTime() + timeout.toNanos();
        try {
            while (true) {
                GenerationTask task = fetch(taskId);
                if (task.status().terminal()) {
                    return task;
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    throw new ProviderException(ProviderFailure.timeout(
                            "Timed out waiting for " + providerId() + " task " + taskId));
                }
                long sleepMillis = Math.min(pollInterval.toMillis(),
                        Math.max(1, Duration.ofNanos(remaining).toMillis()));
                Thread.sleep(sleepMillis);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ProviderException(ProviderFailure.of(
                    ProviderFailure.Category.CANCELED, "interrupted",
                    "Interrupted while waiting for " + taskId), exception);
        }
    }

    default GenerationTask generate(
            VideoGenerationRequest request, Duration timeout, Duration pollInterval) {
        GenerationTask submitted = submit(request);
        if (submitted.status().terminal()) {
            return submitted;
        }
        return await(submitted.taskId(), timeout, pollInterval);
    }
}
