package cn.tolim.cuckoo4j.provider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Atomic write and checksum tests for {@link ArtifactFiles}.
 */
class ArtifactFilesTest {

    @Test
    void writeBytesReplacesTheExistingFileWithoutLeavingTemporaryFiles(@TempDir Path directory)
            throws IOException {
        Path target = directory.resolve("artifact.bin");
        Files.writeString(target, "old-content", StandardCharsets.UTF_8);

        Path written = ArtifactFiles.writeBytes(target, "new-content".getBytes(StandardCharsets.UTF_8));

        assertEquals(target.toAbsolutePath(), written);
        assertEquals("new-content", Files.readString(target, StandardCharsets.UTF_8));
        try (var entries = Files.list(directory)) {
            List<Path> files = entries.toList();
            assertEquals(List.of(target), files);
            assertFalse(files.stream().anyMatch(path -> path.getFileName().toString().endsWith(".part")));
        }
    }

    @Test
    void sha256HelpersMatchKnownDigests(@TempDir Path directory) throws IOException {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                ArtifactFiles.sha256Hex(new byte[0]));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                ArtifactFiles.sha256Hex("abc".getBytes(StandardCharsets.UTF_8)));

        Path file = directory.resolve("digest.txt");
        Files.writeString(file, "abc", StandardCharsets.UTF_8);
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                ArtifactFiles.sha256Hex(file));
        assertEquals(java.util.Map.of(ArtifactFiles.SHA256_ATTRIBUTE,
                        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"),
                ArtifactFiles.checksumAttributes(file));
    }

    @Test
    void writeBase64ProducesTheDecodedContent(@TempDir Path directory) throws IOException {
        Path file = ArtifactFiles.writeBase64(directory, "payload", "txt",
                java.util.Base64.getEncoder().encodeToString(
                        "decoded".getBytes(StandardCharsets.UTF_8)));

        assertEquals("decoded", Files.readString(file, StandardCharsets.UTF_8));
        assertTrue(Files.exists(file));
    }
}