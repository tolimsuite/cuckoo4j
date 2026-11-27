package cn.tolim.cuckoo4j.contract.generation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Normalized provider failure.
 */
public record ProviderFailure(
        Category category,
        String code,
        String message,
        boolean retryable,
        String providerRequestId,
        Map<String, String> details) {

    public enum Category {
        AUTHENTICATION,
        AUTHORIZATION,
        RATE_LIMIT,
        INVALID_REQUEST,
        CONTENT_POLICY,
        NOT_FOUND,
        TIMEOUT,
        SERVER_ERROR,
        INSUFFICIENT_BALANCE,
        NETWORK,
        CANCELED,
        UNKNOWN
    }

    public ProviderFailure {
        Objects.requireNonNull(category, "category");
        code = code == null ? "" : code;
        message = message == null || message.isBlank() ? category.name() : message;
        providerRequestId = providerRequestId == null ? "" : providerRequestId;
        details = details == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    public static ProviderFailure of(Category category, String code, String message) {
        return new ProviderFailure(category, code, message,
                category == Category.RATE_LIMIT || category == Category.TIMEOUT
                        || category == Category.SERVER_ERROR || category == Category.NETWORK,
                "", Map.of());
    }

    public static ProviderFailure timeout(String message) {
        return of(Category.TIMEOUT, "timeout", message);
    }

    public static ProviderFailure unknown(String message) {
        return of(Category.UNKNOWN, "unknown", message);
    }
}