package cn.tolim.cuckoo4j.contract.intent;

import cn.tolim.cuckoo4j.contract.capability.Resolution;

import java.net.URI;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A reference asset supplied to a generation model. The location can be a local {@code file:}
 * URI or a provider-reachable {@code http(s):} URI.
 */
public record MediaReference(
        String id,
        URI location,
        ReferenceRole role,
        String mimeType,
        Optional<Duration> duration,
        Optional<Resolution> resolution,
        Map<String, String> attributes) {

    public MediaReference {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(role, "role");
        mimeType = mimeType == null || mimeType.isBlank() ? guessMimeType(location) : mimeType;
        duration = duration == null ? Optional.empty() : duration;
        resolution = resolution == null ? Optional.empty() : resolution;
        duration.ifPresent(value -> {
            if (value.isNegative()) {
                throw new IllegalArgumentException("Reference duration must not be negative");
            }
        });
        id = id == null || id.isBlank() ? role.name().toLowerCase() + ":" + location : id;
        attributes = attributes == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    public static MediaReference image(URI location) {
        return new MediaReference(null, location, ReferenceRole.REFERENCE_IMAGE, null,
                Optional.empty(), Optional.empty(), Map.of());
    }

    public static MediaReference firstFrame(URI location) {
        return new MediaReference(null, location, ReferenceRole.FIRST_FRAME, null,
                Optional.empty(), Optional.empty(), Map.of());
    }

    public static MediaReference lastFrame(URI location) {
        return new MediaReference(null, location, ReferenceRole.LAST_FRAME, null,
                Optional.empty(), Optional.empty(), Map.of());
    }

    public static MediaReference video(URI location, Duration duration) {
        return new MediaReference(null, location, ReferenceRole.REFERENCE_VIDEO, null,
                Optional.ofNullable(duration), Optional.empty(), Map.of());
    }

    public static MediaReference audio(URI location, Duration duration) {
        return new MediaReference(null, location, ReferenceRole.REFERENCE_AUDIO, null,
                Optional.ofNullable(duration), Optional.empty(), Map.of());
    }

    public MediaReference withId(String newId) {
        return new MediaReference(newId, location, role, mimeType, duration, resolution, attributes);
    }

    public MediaReference withDuration(Duration newDuration) {
        return new MediaReference(id, location, role, mimeType,
                Optional.ofNullable(newDuration), resolution, attributes);
    }

    public MediaReference withResolution(Resolution newResolution) {
        return new MediaReference(id, location, role, mimeType, duration,
                Optional.ofNullable(newResolution), attributes);
    }

    public MediaReference withRole(ReferenceRole newRole) {
        return new MediaReference(id, location, newRole, mimeType, duration, resolution, attributes);
    }

    public MediaReference withAttribute(String key, String value) {
        LinkedHashMap<String, String> copy = new LinkedHashMap<>(attributes);
        copy.put(key, value);
        return new MediaReference(id, location, role, mimeType, duration, resolution, copy);
    }

    public String stringAttribute(String key, String fallback) {
        return attributes.getOrDefault(key, fallback);
    }

    private static String guessMimeType(URI location) {
        String path = location.getPath();
        if (path == null) {
            return "application/octet-stream";
        }
        String lower = path.toLowerCase();
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        if (lower.endsWith(".mp4")) {
            return "video/mp4";
        }
        if (lower.endsWith(".mov")) {
            return "video/quicktime";
        }
        if (lower.endsWith(".mp3")) {
            return "audio/mpeg";
        }
        if (lower.endsWith(".wav")) {
            return "audio/wav";
        }
        if (lower.endsWith(".m4a")) {
            return "audio/mp4";
        }
        return "application/octet-stream";
    }
}