package cn.tolim.cuckoo4j.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceUtilitiesTest {

    @TempDir
    Path temp;

    @Test
    void writesAtomicallyAndHashesContent() throws Exception {
        Path target = temp.resolve("nested/artifact.bin");
        WorkspaceFiles.writeAtomic(target, "hello".getBytes(StandardCharsets.UTF_8));

        assertEquals("hello", Files.readString(target));
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
                WorkspaceFiles.sha256(target));
    }

    @Test
    void janitorDeletesOnlyExpiredFiles() throws Exception {
        Path oldFile = Files.writeString(temp.resolve("old.txt"), "old");
        Path freshFile = Files.writeString(temp.resolve("fresh.txt"), "fresh");
        Files.setLastModifiedTime(oldFile,
                FileTime.from(Instant.now().minus(Duration.ofDays(10))));
        Files.setLastModifiedTime(freshFile, FileTime.from(Instant.now()));

        WorkspaceJanitor janitor = new WorkspaceJanitor(temp, Duration.ofDays(2));

        assertEquals(1, janitor.cleanup());
        assertTrue(Files.notExists(oldFile));
        assertTrue(Files.exists(freshFile));
    }

    @Test
    void janitorIgnoresMissingRoot() {
        WorkspaceJanitor janitor = new WorkspaceJanitor(
                temp.resolve("missing"), Duration.ofSeconds(1));
        assertEquals(0, janitor.cleanup());
    }
}
