package cn.tolim.cuckoo4j.core.pipeline;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Local artifact checksum helper.
 */
public final class ArtifactIntegrity {

    public static final String SHA_256_ATTRIBUTE = "cuckoo4j.sha256";

    private ArtifactIntegrity() {
    }

    /**
     * @param file local file
     * @return SHA-256 hex digest, or empty when the file cannot be read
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
        } catch (IOException | NoSuchAlgorithmException exception) {
            return "";
        }
    }
}