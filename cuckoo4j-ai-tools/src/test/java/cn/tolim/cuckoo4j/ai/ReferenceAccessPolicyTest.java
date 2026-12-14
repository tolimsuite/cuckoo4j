package cn.tolim.cuckoo4j.ai;

import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReferenceAccessPolicyTest {

    @Test
    void remoteOnlyAllowsHttpAndHttps() {
        ReferenceAccessPolicy policy = ReferenceAccessPolicy.remoteOnly();

        assertDoesNotThrow(() -> policy.check(
                MediaReference.image(URI.create("https://example.test/frame.png"))));
        assertDoesNotThrow(() -> policy.check(
                MediaReference.image(URI.create("http://example.test/frame.png"))));
    }

    @Test
    void remoteOnlyRejectsLocalAndCustomSchemes() {
        ReferenceAccessPolicy policy = ReferenceAccessPolicy.remoteOnly();

        IllegalArgumentException local = assertThrows(IllegalArgumentException.class,
                () -> policy.check(MediaReference.image(URI.create("file:///tmp/frame.png"))));
        assertTrue(local.getMessage().contains("http or https"), local.getMessage());

        assertThrows(IllegalArgumentException.class,
                () -> policy.check(MediaReference.image(URI.create("jar:file:/tmp/a.jar!/a.png"))));
    }

    @Test
    void remoteOnlyRejectsLocalHostsAndPrivateAddresses() {
        ReferenceAccessPolicy policy = ReferenceAccessPolicy.remoteOnly();

        for (String uri : new String[]{
                "http://localhost/frame.png",
                "http://127.0.0.1/frame.png",
                "http://0x7f000001/frame.png",
                "http://10.0.0.1/frame.png",
                "http://172.16.0.1/frame.png",
                "http://192.168.1.1/frame.png",
                "http://169.254.169.254/latest/meta-data",
                "http://[::1]/frame.png",
                "http://[fd00::1]/frame.png"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> policy.check(MediaReference.image(URI.create(uri))), uri);
        }

        assertThrows(IllegalArgumentException.class,
                () -> policy.check(MediaReference.image(
                        URI.create("https://user:secret@example.test/frame.png"))));
    }

    @Test
    void remoteOnlyCanRestrictHttpHosts() {
        ReferenceAccessPolicy policy = ReferenceAccessPolicy.remoteOnly(
                Set.of("cdn.example.test", "*.assets.example.test"));

        assertDoesNotThrow(() -> policy.check(
                MediaReference.image(URI.create("https://cdn.example.test/frame.png"))));
        assertDoesNotThrow(() -> policy.check(
                MediaReference.image(URI.create("https://east.assets.example.test/frame.png"))));
        assertThrows(IllegalArgumentException.class,
                () -> policy.check(MediaReference.image(
                        URI.create("https://other.example.test/frame.png"))));
        assertThrows(IllegalArgumentException.class,
                () -> ReferenceAccessPolicy.remoteOnly(Set.of(" ")));
    }

    @Test
    void allowAllPermitsLocalReferences() {
        assertDoesNotThrow(() -> ReferenceAccessPolicy.allowAll()
                .check(MediaReference.image(URI.create("file:///tmp/frame.png"))));
    }
}
