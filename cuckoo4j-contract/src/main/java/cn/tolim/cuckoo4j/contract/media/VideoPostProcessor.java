package cn.tolim.cuckoo4j.contract.media;

import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

/**
 * Executes local video operations.
 */
public interface VideoPostProcessor {

    /**
     * Applies video operations sequentially to {@code source}, writing the final result to
     * {@code target}. The source is expected to be a local file downloaded by the provider.
     */
    MediaArtifact process(URI source, Path target, List<PostProcessOperation> operations);

    /**
     * Concatenates two or more video sources in order.
     */
    MediaArtifact concat(List<URI> sources, Path target);

    /**
     * Concatenates sources with an optional cross-fade. Backends that do not support cross-fades
     * may reject a positive duration.
     */
    default MediaArtifact concat(List<URI> sources, Path target, java.time.Duration crossfade) {
        if (crossfade == null || crossfade.isZero()) {
            return concat(sources, target);
        }
        throw new cn.tolim.cuckoo4j.contract.error.MediaProcessingException(
                "This VideoPostProcessor does not support cross-fades");
    }
}