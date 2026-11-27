package cn.tolim.cuckoo4j.contract.provider;

import cn.tolim.cuckoo4j.contract.generation.AudioGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationResult;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Audio provider.
 *
 * <p>Implementations provide the synchronous {@link #generate(AudioGenerationRequest)} method.
 * The default {@link #generateAsync(AudioGenerationRequest)} runs it on the common fork-join pool;
 * providers with native asynchronous protocols (for example submit-then-poll speech APIs) should
 * override the method and complete the future without blocking the caller.</p>
 */
public interface AudioProvider extends MediaProvider {

    AudioGenerationResult generate(AudioGenerationRequest request);

    /**
     * Synthesizes speech without blocking the calling thread.
     *
     * <p>The default implementation delegates to {@link #generate(AudioGenerationRequest)} on
     * {@link java.util.concurrent.ForkJoinPool#commonPool()}. Exceptions complete the returned
     * future exceptionally; when the delegate throws a runtime exception it is wrapped in a
     * {@link CompletionException}, matching the contract of {@link CompletableFuture#supplyAsync}.</p>
     *
     * @param request normalized speech request
     * @return a future completed with the generated audio
     */
    default CompletableFuture<AudioGenerationResult> generateAsync(AudioGenerationRequest request) {
        Objects.requireNonNull(request, "request");
        return CompletableFuture.supplyAsync(() -> generate(request));
    }
}
