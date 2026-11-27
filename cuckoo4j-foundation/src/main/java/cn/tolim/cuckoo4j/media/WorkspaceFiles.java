package cn.tolim.cuckoo4j.media;

import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Atomic file writes and content checksums for local media artifacts.
 */
public final class WorkspaceFiles {

    public static final String SHA_256_ATTRIBUTE = "cuckoo4j.sha256";

    private WorkspaceFiles() {
    }

    /**
     * Writes bytes through a sibling temporary file and moves the result into place when the file
     * system supports atomic moves.
     *
     * @param target destination
     * @param bytes  content
     * @return the target path
     */
    public static Path writeAtomic(Path target, byte[] bytes) {
        Path absolute = target.toAbsolutePath().normalize();
        Path parent = absolute.getParent();
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temporary = absolute.resolveSibling(
                    "." + absolute.getFileName() + "." + UUID.randomUUID() + ".tmp");
            Files.write(temporary, bytes);
            try {
                Files.move(temporary, absolute,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING);
            }
            return absolute;
        } catch (IOException exception) {
            throw new MediaProcessingException("Cannot atomically write " + target, exception);
        }
    }

    /**
     * @param file local file
     * @return lower-case SHA-256 hex digest
     */
    public static String sha256(Path file) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var stream = Files.newInputStream(file)) {
                byte[] buffer = new byte[16 * 1024];
                int read;
                while ((read = stream.read(buffer)) >= 0) {
                    if (read > 0) {
                        digest.update(buffer, 0, read);
                    }
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException exception) {
            throw new MediaProcessingException("Cannot hash " + file, exception);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}