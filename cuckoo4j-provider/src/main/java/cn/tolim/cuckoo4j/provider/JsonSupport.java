package cn.tolim.cuckoo4j.provider;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.function.Consumer;

/**
 * Shared Jackson configuration for provider adapters.
 */
public final class JsonSupport {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private JsonSupport() {
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }

    public static JsonNode parse(String json) {
        try {
            return MAPPER.readTree(json == null ? "" : json);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid JSON response: " + abbreviate(json), exception);
        }
    }

    public static ObjectNode object() {
        return MAPPER.createObjectNode();
    }

    public static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Cannot serialize provider payload", exception);
        }
    }

    public static ObjectNode edit(JsonNode node, Consumer<ObjectNode> editor) {
        ObjectNode copy = node != null && node.isObject()
                ? ((ObjectNode) node).deepCopy()
                : MAPPER.createObjectNode();
        editor.accept(copy);
        return copy;
    }

    public static String text(JsonNode node, String pointer, String fallback) {
        if (node == null) {
            return fallback;
        }
        JsonNode value = node.at(pointer);
        return value.isMissingNode() || value.isNull() ? fallback : value.asText();
    }

    public static String firstText(JsonNode node, String fallback, String... pointers) {
        for (String pointer : pointers) {
            String value = text(node, pointer, null);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return fallback;
    }

    public static int intValue(JsonNode node, String pointer, int fallback) {
        if (node == null) {
            return fallback;
        }
        JsonNode value = node.at(pointer);
        return value.isNumber() ? value.asInt() : fallback;
    }

    public static long longValue(JsonNode node, String pointer, long fallback) {
        if (node == null) {
            return fallback;
        }
        JsonNode value = node.at(pointer);
        return value.isNumber() ? value.asLong() : fallback;
    }

    public static double doubleValue(JsonNode node, String pointer, double fallback) {
        if (node == null) {
            return fallback;
        }
        JsonNode value = node.at(pointer);
        return value.isNumber() ? value.asDouble() : fallback;
    }

    public static String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= 500 ? value : value.substring(0, 500) + "...";
    }
}