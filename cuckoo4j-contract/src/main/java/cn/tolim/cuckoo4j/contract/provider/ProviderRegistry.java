package cn.tolim.cuckoo4j.contract.provider;

import cn.tolim.cuckoo4j.contract.capability.CapabilityRegistry;

import java.util.List;
import java.util.Optional;

/**
 * Provider and capability index used by the pipeline.
 */
public interface ProviderRegistry extends CapabilityRegistry {

    List<MediaProvider> providers();

    Optional<MediaProvider> findProvider(String providerId);

    /**
     * Finds the provider that owns a model id.
     */
    default Optional<MediaProvider> findProviderForModel(String modelId) {
        return providers().stream()
                .filter(provider -> provider.capabilities().stream()
                        .anyMatch(model -> model.modelId().equals(modelId)))
                .findFirst();
    }
}