package cn.tolim.cuckoo4j.contract.generation;

import java.util.Objects;

/**
 * One embedded text with a defensive copy of its float vector.
 */
public record EmbeddingVector(String text, float[] values) {

    public EmbeddingVector {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(values, "values");
        if (values.length == 0) {
            throw new IllegalArgumentException("Embedding vector must not be empty");
        }
        values = values.clone();
    }

    @Override
    public float[] values() {
        return values.clone();
    }

    public int dimensions() {
        return values.length;
    }
}