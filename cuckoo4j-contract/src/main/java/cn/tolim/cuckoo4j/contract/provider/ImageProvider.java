package cn.tolim.cuckoo4j.contract.provider;

import cn.tolim.cuckoo4j.contract.generation.ImageGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationResult;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Image provider.
 *
 * <p>Implementations provide the synchronous {@link #generate(ImageGenerationRequest)} method.
 * The default {@link #generateAsync(ImageGenerationRequest)} runs it on the common fork-join pool;
 * providers with native asynchronous protocols (for example submit-then-poll APIs) should override
 * the method and complete the future without blocking the caller.</p>
 */
public interface ImageProvider extends MediaProvider {

    ImageGenerationResult generate(ImageGenerationRequest request);

    /**
     * Generates images without blocking the calling thread.
     *
     * <p>The default implementation delegates to {@link #generate(ImageGenerationRequest)} on
     * {@link java.util.concurrent.ForkJoinPool#commonPool()}. Exceptions complete the returned
     * future exceptionally; when the delegate throws a runtime exception it is wrapped in a
     * {@link CompletionException}, matching the contract of {@link CompletableFuture#supplyAsync}.</p>
     *
     * @param request normalized image request
     * @return a future completed with the generated images
     */
    default CompletableFuture<ImageGenerationResult> generateAsync(ImageGenerationRequest request) {
        Objects.requireNonNull(request, "request");
        return CompletableFuture.supplyAsync(() -> generate(request));
    }
}
