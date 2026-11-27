package cn.tolim.cuckoo4j.contract.media;

import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

/**
 * Executes local audio operations. Retiming must preserve pitch.
 */
public interface AudioPostProcessor {

    /**
     * Applies audio operations sequentially to a local source file.
     */
    MediaArtifact process(URI source, Path target, List<PostProcessOperation> operations);

    MediaArtifact concat(List<URI> sources, Path target);
}