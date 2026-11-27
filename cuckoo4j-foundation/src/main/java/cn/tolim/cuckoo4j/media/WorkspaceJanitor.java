package cn.tolim.cuckoo4j.media;

import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;

/**
 * Deletes expired regular files below a workspace root. Symlinks are never followed.
 *
 * <p>This is a developer-facing utility, not a scheduler. Applications can call {@link #cleanup()}
 * on their own schedule or use the Spring starter's optional startup cleanup.</p>
 */
public final class WorkspaceJanitor {

    private final Path root;
    private final Duration retention;

    public WorkspaceJanitor(Path root, Duration retention) {
        this.root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
        this.retention = Objects.requireNonNull(retention, "retention");
        if (retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException("retention must be positive");
        }
    }

    public Path root() {
        return root;
    }

    public Duration retention() {
        return retention;
    }

    /**
     * @return number of expired files removed
     */
    public synchronized int cleanup() {
        if (!Files.isDirectory(root)) {
            return 0;
        }
        Instant cutoff = Instant.now().minus(retention);
        int removed = 0;
        try (var stream = Files.walk(root)) {
            var candidates = stream
                    .filter(path -> !path.equals(root))
                    .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparing(Path::toString))
                    .toList();
            for (Path file : candidates) {
                try {
                    if (Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS)
                            .toInstant().isBefore(cutoff) && Files.deleteIfExists(file)) {
                        removed++;
                    }
                } catch (IOException ignored) {
                    // A concurrent writer may have removed or replaced the file; keep cleaning.
                }
            }
        } catch (IOException exception) {
            throw new MediaProcessingException("Cannot clean workspace " + root, exception);
        }
        removeEmptyDirectories(root);
        return removed;
    }

    private static void removeEmptyDirectories(Path directory) {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (var stream = Files.walk(directory)) {
            var dirs = stream
                    .filter(path -> !path.equals(directory))
                    .filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparingInt((Path path) -> path.getNameCount()).reversed())
                    .toList();
            for (Path dir : dirs) {
                try (var children = Files.list(dir)) {
                    if (children.findAny().isEmpty()) {
                        Files.deleteIfExists(dir);
                    }
                } catch (IOException ignored) {
                    // Best-effort cleanup.
                }
            }
        } catch (IOException ignored) {
            // Best-effort cleanup.
        }
    }
}