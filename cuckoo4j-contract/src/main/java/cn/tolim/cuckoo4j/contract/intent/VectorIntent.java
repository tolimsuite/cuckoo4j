package cn.tolim.cuckoo4j.contract.intent;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;

import java.util.List;
import java.util.Objects;

/**
 * A text embedding intent.
 */
public record VectorIntent(
        RequestContext context,
        List<String> texts,
        int dimensions,
        DistanceMetric metric,
        boolean query) implements MediaIntent {

    public VectorIntent {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(texts, "texts");
        Objects.requireNonNull(metric, "metric");
        texts = List.copyOf(texts);
        if (texts.isEmpty() || texts.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("Vector intent requires non-blank texts");
        }
        if (dimensions <= 0) {
            throw new IllegalArgumentException("dimensions must be positive");
        }
    }

    public static VectorIntent of(List<String> texts, int dimensions, DistanceMetric metric) {
        return new VectorIntent(RequestContext.of(""), texts, dimensions, metric, false);
    }

    @Override
    public Modality modality() {
        return Modality.VECTOR;
    }

    public VectorIntent withContext(RequestContext newContext) {
        return new VectorIntent(newContext, texts, dimensions, metric, query);
    }
}