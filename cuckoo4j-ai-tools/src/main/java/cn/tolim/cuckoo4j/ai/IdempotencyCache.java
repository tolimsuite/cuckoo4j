package cn.tolim.cuckoo4j.ai;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Bounded, process-local replay cache for explicit agent request keys.
 *
 * <p>The cache implements at-most-once semantics for any result reached after a provider call may
 * have started. A concurrent caller with the same key and arguments waits for the first result and
 * receives the identical JSON. Once a provider attempt may have happened, failures are retained
 * for the TTL as well; callers must use a new key to intentionally retry. Errors raised before a
 * provider call (validation, planning, budget approval) release the key so a corrected or approved
 * request may reuse it.</p>
 */
final class IdempotencyCache {

    static final Duration DEFAULT_TTL = Duration.ofMinutes(30);
    static final int DEFAULT_MAX_ENTRIES = 1024;

    private static final int MAX_KEY_LENGTH = 200;
    private static final Set<String> PRE_PROVIDER_ERRORS = Set.of(
            "INVALID_ARGUMENT", "NO_CAPABLE_MODEL", "PLANNING_FAILED", "approval-required",
            "PLAN_NOT_FOUND", "PLAN_IN_USE");

    private record Entry(String fingerprint, CompletableFuture<String> result, long createdAt) {
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Duration ttl;
    private final int maxEntries;
    private final LongSupplier nanoTime;

    IdempotencyCache() {
        this(DEFAULT_TTL, DEFAULT_MAX_ENTRIES, System::nanoTime);
    }

    IdempotencyCache(Duration ttl, int maxEntries, LongSupplier nanoTime) {
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("ttl must be positive");
        }
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive");
        }
        this.ttl = ttl;
        this.maxEntries = maxEntries;
        this.nanoTime = nanoTime;
    }

    String execute(String tool, String key, String fingerprint, Supplier<String> action) {
        String requestKey = validateKey(key);
        if (requestKey == null) {
            return action.get();
        }

        Entry entry;
        boolean owner;
        synchronized (this) {
            purgeExpired();
            Entry existing = entries.get(requestKey);
            if (existing != null) {
                if (!existing.fingerprint().equals(fingerprint)) {
                    return CuckooJson.error(tool, "IDEMPOTENCY_CONFLICT",
                            "request_key was already used with different arguments");
                }
                entry = existing;
                owner = false;
            } else {
                entry = new Entry(fingerprint, new CompletableFuture<>(), nanoTime.getAsLong());
                entries.put(requestKey, entry);
                owner = true;
                evictOverflow();
            }
        }

        if (!owner) {
            return await(entry);
        }

        try {
            String json = action.get();
            String errorCode = CuckooJson.errorCode(json);
            if (errorCode != null && PRE_PROVIDER_ERRORS.contains(errorCode)) {
                synchronized (this) {
                    entries.remove(requestKey, entry);
                }
            } else {
                synchronized (this) {
                    entries.replace(requestKey, entry,
                            new Entry(fingerprint, entry.result(), nanoTime.getAsLong()));
                }
            }
            entry.result().complete(json);
            return json;
        } catch (RuntimeException | Error exception) {
            synchronized (this) {
                entries.remove(requestKey, entry);
            }
            entry.result().completeExceptionally(exception);
            throw exception;
        }
    }

    private static String await(Entry entry) {
        try {
            return entry.result().join();
        } catch (CompletionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw exception;
        }
    }

    private static String validateKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String value = key.trim();
        if (value.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "requestKey must be at most " + MAX_KEY_LENGTH + " characters");
        }
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            boolean allowed = character >= 'a' && character <= 'z'
                    || character >= 'A' && character <= 'Z'
                    || character >= '0' && character <= '9'
                    || character == '-' || character == '_' || character == '.'
                    || character == ':';
            if (!allowed) {
                throw new IllegalArgumentException(
                        "requestKey may contain only letters, digits, '.', '_', ':' and '-'");
            }
        }
        return value;
    }

    static String fingerprint(String tool, String... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, tool);
            for (String part : parts) {
                update(digest, part);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
        digest.update((byte) (bytes.length >>> 24));
        digest.update((byte) (bytes.length >>> 16));
        digest.update((byte) (bytes.length >>> 8));
        digest.update((byte) bytes.length);
        digest.update(bytes);
    }

    private void purgeExpired() {
        long now = nanoTime.getAsLong();
        long ttlNanos = ttl.toNanos();
        Iterator<Map.Entry<String, Entry>> iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next().getValue();
            if (entry.result().isDone() && now - entry.createdAt() >= ttlNanos) {
                iterator.remove();
            }
        }
    }

    private void evictOverflow() {
        while (entries.size() > maxEntries) {
            Iterator<Map.Entry<String, Entry>> iterator = entries.entrySet().iterator();
            boolean removed = false;
            while (iterator.hasNext()) {
                Entry candidate = iterator.next().getValue();
                if (candidate.result().isDone()) {
                    iterator.remove();
                    removed = true;
                    break;
                }
            }
            if (!removed) {
                return;
            }
        }
    }
}
