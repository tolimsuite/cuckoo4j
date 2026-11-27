package cn.tolim.cuckoo4j.contract.capability;

import cn.tolim.cuckoo4j.contract.Modality;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * What an embedding/vector model can ingest and produce.
 */
public record VectorCapability(
        Set<Integer> dimensions,
        Set<DistanceMetric> metrics,
        int maxBatchSize,
        int maxInputTokens,
        Set<Feature> features) implements ModalityCapability {

    public enum Feature {
        TEXT,
        MULTIMODAL,
        SPARSE,
        QUERY_DOCUMENT,
        TIME_ALIGNMENT
    }

    public VectorCapability {
        dimensions = immutableSet(dimensions, "dimensions");
        metrics = immutableSet(metrics, "metrics");
        features = immutableSet(features, "features");
        if (dimensions.stream().anyMatch(dimension -> dimension <= 0)) {
            throw new IllegalArgumentException("Vector dimensions must be positive");
        }
        if (maxBatchSize <= 0) {
            throw new IllegalArgumentException("maxBatchSize must be positive");
        }
        if (maxInputTokens <= 0) {
            throw new IllegalArgumentException("maxInputTokens must be positive");
        }
    }

    public static VectorCapability standard(
            Set<Integer> dimensions,
            Set<DistanceMetric> metrics,
            int maxBatchSize,
            int maxInputTokens,
            Set<Feature> features) {
        return new VectorCapability(dimensions, metrics, maxBatchSize, maxInputTokens, features);
    }

    @Override
    public Modality modality() {
        return Modality.VECTOR;
    }

    public boolean supportsDimension(int dimension) {
        return dimensions.contains(dimension);
    }

    public boolean supports(DistanceMetric metric) {
        return metrics.contains(metric);
    }

    public boolean supports(Feature feature) {
        return features.contains(feature);
    }

    public int defaultDimension() {
        return dimensions.stream().mapToInt(Integer::intValue).max().orElse(1024);
    }

    private static <T> Set<T> immutableSet(Set<T> value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(value));
    }
}