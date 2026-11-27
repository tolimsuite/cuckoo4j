package cn.tolim.cuckoo4j.contract.provider;

import cn.tolim.cuckoo4j.contract.generation.EmbeddingRequest;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingResult;

/**
 * Synchronous embedding provider.
 */
public interface EmbeddingProvider extends MediaProvider {

    EmbeddingResult embed(EmbeddingRequest request);
}
