package cn.tolim.cuckoo4j.core.registry;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.CapabilityRegistry;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.provider.MediaProvider;
import cn.tolim.cuckoo4j.contract.provider.ProviderRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Thread-safe in-memory provider and capability registry.
 *
 * <p>The class implements both {@link ProviderRegistry} and {@link CapabilityRegistry}. Registration
 * is atomic: a provider with a duplicate id or a model with a duplicate provider/model key is
 * rejected without partially mutating the registry.</p>
 */
public final class DefaultProviderRegistry implements ProviderRegistry, CapabilityRegistry {

    private static final Comparator<ModelCapabilities> MODEL_ORDER =
            Comparator.comparing(ModelCapabilities::providerId)
                    .thenComparing(ModelCapabilities::modelId);

    private final Map<String, MediaProvider> providers = new LinkedHashMap<>();
    private final Map<String, ModelCapabilities> models = new LinkedHashMap<>();

    public DefaultProviderRegistry() {
    }

    public DefaultProviderRegistry(Collection<? extends MediaProvider> initialProviders) {
        initialProviders.forEach(this::register);
    }

    /**
     * Registers one provider and all of its model capabilities.
     *
     * @param provider provider to register
     */
    public synchronized void register(MediaProvider provider) {
        Objects.requireNonNull(provider, "provider");
        String providerId = provider.providerId();
        if (providerId == null || providerId.isBlank()) {
            throw new IllegalArgumentException("Provider id must not be blank");
        }
        if (providers.containsKey(providerId)) {
            throw new IllegalArgumentException("Provider already registered: " + providerId);
        }
        List<ModelCapabilities> providerModels = provider.capabilities();
        if (providerModels == null || providerModels.isEmpty()) {
            throw new IllegalArgumentException("Provider " + providerId + " exposes no capabilities");
        }
        Map<String, ModelCapabilities> additions = new LinkedHashMap<>();
        for (ModelCapabilities model : providerModels) {
            Objects.requireNonNull(model, "model capability");
            if (!providerId.equals(model.providerId())) {
                throw new IllegalArgumentException(
                        "Model " + model.modelId() + " reports provider " + model.providerId()
                                + " but is registered under " + providerId);
            }
            if (models.containsKey(model.key()) || additions.put(model.key(), model) != null) {
                throw new IllegalArgumentException("Model already registered: " + model.key());
            }
        }
        providers.put(providerId, provider);
        models.putAll(additions);
    }

    @Override
    public synchronized List<MediaProvider> providers() {
        return providers.values().stream()
                .sorted(Comparator.comparing(MediaProvider::providerId))
                .toList();
    }

    @Override
    public synchronized Optional<MediaProvider> findProvider(String providerId) {
        return Optional.ofNullable(providers.get(providerId));
    }

    @Override
    public synchronized List<ModelCapabilities> all() {
        return models.values().stream().sorted(MODEL_ORDER).toList();
    }

    @Override
    public synchronized Optional<ModelCapabilities> find(String providerId, String modelId) {
        return Optional.ofNullable(models.get(providerId + "/" + modelId));
    }

    @Override
    public synchronized List<ModelCapabilities> byModality(Modality modality) {
        Objects.requireNonNull(modality, "modality");
        List<ModelCapabilities> result = new ArrayList<>();
        for (ModelCapabilities model : models.values()) {
            if (model.supports(modality)) {
                result.add(model);
            }
        }
        result.sort(MODEL_ORDER);
        return List.copyOf(result);
    }
}