package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Maps provider HTTP errors to the normalized {@link ProviderFailure} vocabulary.
 */
public final class HttpErrors {

    private HttpErrors() {
    }

    public static ProviderFailure map(int status, String body, String requestId) {
        JsonNode json = parseQuietly(body);
        String code = JsonSupport.firstText(json, "", "/code", "/error/code", "/base_resp/status_code");
        String message = JsonSupport.firstText(json, "",
                "/message", "/error/message", "/error", "/base_resp/status_msg", "/msg");
        if (message.isBlank()) {
            message = "HTTP " + status + ": " + JsonSupport.abbreviate(body);
        }
        ProviderFailure.Category category = category(status, body);
        boolean retryable = status == 408 || status == 425 || status == 429 || status >= 500;
        Map<String, String> details = new LinkedHashMap<>();
        details.put("httpStatus", Integer.toString(status));
        if (!body.isBlank()) {
            details.put("body", JsonSupport.abbreviate(body));
        }
        return new ProviderFailure(category, code, message, retryable,
                requestId == null ? "" : requestId, details);
    }

    public static ProviderFailure network(String message, Throwable cause) {
        return new ProviderFailure(ProviderFailure.Category.NETWORK, "network",
                message == null ? cause.getClass().getSimpleName() : message,
                true, "", Map.of("cause", cause.getClass().getName()));
    }

    public static ProviderFailure.Category category(int status, String body) {
        if (status == 401) {
            return ProviderFailure.Category.AUTHENTICATION;
        }
        if (status == 402) {
            return ProviderFailure.Category.INSUFFICIENT_BALANCE;
        }
        if (status == 403) {
            return ProviderFailure.Category.AUTHORIZATION;
        }
        if (status == 404) {
            return ProviderFailure.Category.NOT_FOUND;
        }
        if (status == 408) {
            return ProviderFailure.Category.TIMEOUT;
        }
        if (status == 429) {
            return ProviderFailure.Category.RATE_LIMIT;
        }
        if (status >= 500) {
            return ProviderFailure.Category.SERVER_ERROR;
        }
        String lower = body == null ? "" : body.toLowerCase();
        if (lower.contains("sensitive") || lower.contains("content policy")
                || lower.contains("moderation") || lower.contains("审核")
                || lower.contains("违规") || lower.contains("risk_control")) {
            return ProviderFailure.Category.CONTENT_POLICY;
        }
        return ProviderFailure.Category.INVALID_REQUEST;
    }

    private static JsonNode parseQuietly(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return JsonSupport.parse(body);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}