package cn.tolim.cuckoo4j.contract.capability;

import cn.tolim.cuckoo4j.contract.Modality;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Capability record for one provider model. A model may expose multiple modalities; for example
 * an embedding model can support text and multimodal vectors.
 */
public record ModelCapabilities(
        String providerId,
        String modelId,
        String displayName,
        Map<Modality, ModalityCapability> capabilities,
        CostProfile costProfile,
        Map<String, String> attributes) {

    public ModelCapabilities {
        Objects.requireNonNull(providerId, "providerId");
        Objects.requireNonNull(modelId, "modelId");
        if (providerId.isBlank() || modelId.isBlank()) {
            throw new IllegalArgumentException("providerId and modelId must not be blank");
        }
        displayName = displayName == null || displayName.isBlank() ? modelId : displayName;
        Objects.requireNonNull(capabilities, "capabilities");
        if (capabilities.isEmpty()) {
            throw new IllegalArgumentException("At least one modality capability is required");
        }
        EnumMap<Modality, ModalityCapability> capabilityCopy = new EnumMap<>(Modality.class);
        capabilities.forEach((modality, capability) -> {
            Objects.requireNonNull(modality, "modality");
            Objects.requireNonNull(capability, "capability");
            if (capability.modality() != modality) {
                throw new IllegalArgumentException(
                        "Capability " + capability.getClass().getSimpleName()
                                + " is registered under " + modality
                                + " but reports " + capability.modality());
            }
            capabilityCopy.put(modality, capability);
        });
        capabilities = Collections.unmodifiableMap(capabilityCopy);
        Objects.requireNonNull(costProfile, "costProfile");
        attributes = attributes == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    public static ModelCapabilities of(
            String providerId,
            String modelId,
            String displayName,
            List<? extends ModalityCapability> capabilities,
            CostProfile costProfile,
            Map<String, String> attributes) {
        EnumMap<Modality, ModalityCapability> map = new EnumMap<>(Modality.class);
        for (ModalityCapability capability : capabilities) {
            ModalityCapability previous = map.put(capability.modality(), capability);
            if (previous != null) {
                throw new IllegalArgumentException("Duplicate capability for " + capability.modality());
            }
        }
        return new ModelCapabilities(providerId, modelId, displayName, map, costProfile, attributes);
    }

    public static ModelCapabilities video(
            String providerId,
            String modelId,
            VideoCapability capability,
            CostProfile costProfile) {
        return of(providerId, modelId, modelId, List.of(capability), costProfile, Map.of());
    }

    public static ModelCapabilities image(
            String providerId,
            String modelId,
            ImageCapability capability,
            CostProfile costProfile) {
        return of(providerId, modelId, modelId, List.of(capability), costProfile, Map.of());
    }

    public static ModelCapabilities audio(
            String providerId,
            String modelId,
            AudioCapability capability,
            CostProfile costProfile) {
        return of(providerId, modelId, modelId, List.of(capability), costProfile, Map.of());
    }

    public static ModelCapabilities vector(
            String providerId,
            String modelId,
            VectorCapability capability,
            CostProfile costProfile) {
        return of(providerId, modelId, modelId, List.of(capability), costProfile, Map.of());
    }

    public String key() {
        return providerId + "/" + modelId;
    }

    public boolean supports(Modality modality) {
        return capabilities.containsKey(modality);
    }

    public Optional<VideoCapability> video() {
        return optional(Modality.VIDEO, VideoCapability.class);
    }

    public Optional<AudioCapability> audio() {
        return optional(Modality.AUDIO, AudioCapability.class);
    }

    public Optional<ImageCapability> image() {
        return optional(Modality.IMAGE, ImageCapability.class);
    }

    public Optional<VectorCapability> vector() {
        return optional(Modality.VECTOR, VectorCapability.class);
    }

    public <T extends ModalityCapability> Optional<T> optional(Modality modality, Class<T> type) {
        ModalityCapability capability = capabilities.get(modality);
        return type.isInstance(capability) ? Optional.of(type.cast(capability)) : Optional.empty();
    }
}