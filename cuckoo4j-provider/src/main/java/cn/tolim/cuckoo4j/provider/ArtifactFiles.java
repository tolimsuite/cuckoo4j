package cn.tolim.cuckoo4j.provider;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * File helpers for provider artifacts. Providers download remote results eagerly so later media
 * post-processing always sees local files.
 *
 * <p>Every write produced by this class is atomic where the file system supports it: content is
 * written to a temporary sibling and moved over the target. Downloads through
 * {@link #download(JsonHttpClient, URI, Path, String, String, Map, DownloadPolicy)} use the same
 * mechanism, so readers never observe a partially written artifact.</p>
 */
public final class ArtifactFiles {

    /** Attribute name carrying the lower-case SHA-256 digest of a local artifact. */
    public static final String SHA256_ATTRIBUTE = "sha256";

    private ArtifactFiles() {
    }

    /**
     * Allocates a unique artifact file name inside the directory and creates the directory.
     *
     * @param directory directory that receives the artifact
     * @param prefix    file name prefix
     * @param extension file extension without the dot
     * @return an absolute path that does not exist yet
     */
    public static Path outputFile(Path directory, String prefix, String extension) {
        try {
            Path absolute = directory.toAbsolutePath().normalize();
            Files.createDirectories(absolute);
            String safePrefix = sanitize(prefix == null || prefix.isBlank() ? "artifact" : prefix);
            String safeExtension = sanitize(extension == null || extension.isBlank() ? "bin" : extension);
            String name = safePrefix + "-" + UUID.randomUUID().toString().substring(0, 12)
                    + "." + safeExtension;
            return absolute.resolve(name);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot create artifact directory " + directory, exception);
        }
    }

    /**
     * Decodes base64 data, optionally wrapped in a data URI, and writes it atomically.
     *
     * @param directory directory that receives the artifact
     * @param prefix    file name prefix
     * @param extension file extension without the dot
     * @param data      base64 or data URI payload
     * @return the written file
     */
    public static Path writeBase64(Path directory, String prefix, String extension, String data) {
        byte[] bytes = Base64.getDecoder().decode(stripDataUri(data));
        return writeBytes(outputFile(directory, prefix, extension), bytes);
    }

    /**
     * Decodes hexadecimal data and writes it atomically.
     *
     * @param directory directory that receives the artifact
     * @param prefix    file name prefix
     * @param extension file extension without the dot
     * @param data      hexadecimal payload
     * @return the written file
     */
    public static Path writeHex(Path directory, String prefix, String extension, String data) {
        byte[] bytes = HexFormat.of().parseHex(data.trim());
        return writeBytes(outputFile(directory, prefix, extension), bytes);
    }

    /**
     * Writes bytes atomically through a temporary sibling file.
     *
     * @param target target file, parent directories are created
     * @param bytes  content to write
     * @return the target path
     */
    public static Path writeBytes(Path target, byte[] bytes) {
        Path absolute = target.toAbsolutePath().normalize();
        Path parent = absolute.getParent();
        Path temp = null;
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            temp = Files.createTempFile(parent, "artifact-", ".part");
            Files.write(temp, bytes);
            moveIntoPlace(temp, absolute);
            return absolute;
        } catch (IOException exception) {
            deleteQuietly(temp);
            throw new UncheckedIOException("Cannot write artifact " + target, exception);
        }
    }

    /**
     * Downloads an artifact into the directory using the supplied download policy.
     *
     * @param client    HTTP client
     * @param uri       artifact URI
     * @param directory directory that receives the artifact
     * @param prefix    file name prefix
     * @param extension requested extension, or blank to derive it from the URI path
     * @param headers   request headers
     * @param policy    download policy
     * @return the written file
     */
    public static Path download(JsonHttpClient client, URI uri, Path directory, String prefix,
                                String extension, Map<String, String> headers,
                                DownloadPolicy policy) {
        Path target = outputFile(directory, prefix, extension(extension, uri));
        return client.download(uri, target, headers, policy);
    }

    /**
     * Downloads an artifact with the client's default download policy.
     *
     * @param client    HTTP client
     * @param uri       artifact URI
     * @param directory directory that receives the artifact
     * @param prefix    file name prefix
     * @param extension requested extension, or blank to derive it from the URI path
     * @param headers   request headers
     * @return the written file
     */
    public static Path download(JsonHttpClient client, URI uri, Path directory, String prefix,
                                String extension, Map<String, String> headers) {
        return download(client, uri, directory, prefix, extension, headers,
                DownloadPolicy.defaults());
    }

    /**
     * Computes the SHA-256 digest of a local file.
     *
     * @param path file to hash
     * @return the lower-case hexadecimal digest
     * @throws UncheckedIOException when the file cannot be read
     */
    public static String sha256Hex(Path path) {
        MessageDigest digest = sha256();
        byte[] buffer = new byte[8192];
        try (InputStream input = Files.newInputStream(path)) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot hash artifact " + path, exception);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Computes the SHA-256 digest of a byte array.
     *
     * @param bytes content to hash
     * @return the lower-case hexadecimal digest
     */
    public static String sha256Hex(byte[] bytes) {
        return HexFormat.of().formatHex(sha256().digest(bytes));
    }

    /**
     * Builds the artifact attributes for a local file, currently its SHA-256 digest.
     *
     * @param path local file
     * @return a single-entry unmodifiable attribute map
     */
    public static Map<String, String> checksumAttributes(Path path) {
        return Map.of(SHA256_ATTRIBUTE, sha256Hex(path));
    }

    /**
     * @param mimeType MIME type
     * @return the conventional file extension for common media types
     */
    public static String extensionForMime(String mimeType) {
        if (mimeType == null) {
            return "bin";
        }
        return switch (mimeType.toLowerCase(Locale.ROOT)) {
            case "video/mp4" -> "mp4";
            case "video/quicktime" -> "mov";
            case "audio/mpeg", "audio/mp3" -> "mp3";
            case "audio/wav", "audio/x-wav" -> "wav";
            case "audio/mp4" -> "m4a";
            case "image/png" -> "png";
            case "image/jpeg" -> "jpg";
            case "image/webp" -> "webp";
            default -> {
                int slash = mimeType.indexOf('/');
                yield slash >= 0 && slash + 1 < mimeType.length()
                        ? sanitize(mimeType.substring(slash + 1))
                        : "bin";
            }
        };
    }

    /**
     * @param requested requested extension, may be blank
     * @param uri       URI used to derive an extension when none was requested
     * @return the effective extension
     */
    public static String extension(String requested, URI uri) {
        if (requested != null && !requested.isBlank()) {
            return requested;
        }
        String path = uri.getPath();
        if (path == null) {
            return "bin";
        }
        int dot = path.lastIndexOf('.');
        return dot >= 0 && dot + 1 < path.length() ? path.substring(dot + 1) : "bin";
    }

    /**
     * @param path local file
     * @return the file size, or {@code 0} when it cannot be read
     */
    public static long size(Path path) {
        try {
            return Files.size(path);
        } catch (IOException exception) {
            return 0L;
        }
    }

    /**
     * @param value arbitrary text
     * @return the text reduced to characters safe for a file name
     */
    public static String sanitize(String value) {
        return value.replaceAll("[^A-Za-z0-9._-]", "-");
    }

    /**
     * Moves a completed temporary file over its target, atomically when supported.
     *
     * @param source temporary file
     * @param target final path
     * @throws IOException when the move fails
     */
    static void moveIntoPlace(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException | FileAlreadyExistsException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best effort cleanup; the original failure is more relevant.
        }
    }

    private static String stripDataUri(String data) {
        if (data == null) {
            throw new IllegalArgumentException("Base64 data must not be null");
        }
        int comma = data.indexOf(',');
        return data.startsWith("data:") && comma >= 0 ? data.substring(comma + 1) : data;
    }
}