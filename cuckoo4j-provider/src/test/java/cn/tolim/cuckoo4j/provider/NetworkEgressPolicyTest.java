package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.error.ProviderException;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic tests for {@link NetworkEgressPolicy}; no test performs external DNS or network
 * I/O.
 */
class NetworkEgressPolicyTest {

    @Test
    void allowAllAcceptsLocalAndPrivateDestinations() {
        NetworkEgressPolicy policy = NetworkEgressPolicy.allowAll();

        assertFalse(policy.isPublicOnly());
        assertFalse(policy.requiresRedirectValidation());
        assertDoesNotThrow(() -> policy.check(URI.create("http://127.0.0.1:8080/v1")));
        assertDoesNotThrow(() -> policy.check(URI.create("http://[::1]:8080/v1")));
    }

    @Test
    void publicOnlyRejectsSchemesCredentialsAndLocalNames() {
        NetworkEgressPolicy policy = policyReturning("93.184.216.34");

        assertTrue(policy.isPublicOnly());
        assertTrue(policy.requiresRedirectValidation());
        assertRejected(policy, "ftp://example.com/file");
        assertRejected(policy, "http://user:secret@example.com/v1");
        assertRejected(policy, "http://localhost/v1");
        assertRejected(policy, "http://service.local/v1");
        assertRejected(policy, "http://metadata.internal/v1");
        assertRejected(policy, "http://router.home.arpa/v1");
        assertRejected(policy, "http://localhost./v1");
    }

    @Test
    void publicOnlyRejectsResolvedPrivateAndReservedAddresses() {
        for (String address : new String[] {
                "0.0.0.0",
                "127.0.0.1",
                "10.0.0.1",
                "100.64.0.1",
                "169.254.1.1",
                "172.16.0.1",
                "192.0.0.8",
                "192.0.2.1",
                "192.168.1.1",
                "198.18.0.1",
                "198.51.100.1",
                "203.0.113.1",
                "224.0.0.1",
                "240.0.0.1",
                "255.255.255.255",
                "::",
                "::1",
                "fc00::1",
                "fe80::1",
                "ff02::1",
                "2001:db8::1",
                "2001::1",
                "2002:7f00:1::1",
                "64:ff9b::7f00:1",
                "::ffff:127.0.0.1",
                "::192.168.1.1",
                "::7f00:1"
        }) {
            assertRejected(policyReturning(address), "http://gateway.example/v1");
        }
    }

    @Test
    void publicOnlyAcceptsPublicIpv4AndIpv6() {
        assertDoesNotThrow(() -> policyReturning("93.184.216.34")
                .check(URI.create("https://gateway.example/v1")));
        assertDoesNotThrow(() -> policyReturning("2606:4700:4700::1111")
                .check(URI.create("https://gateway.example/v1")));
    }

    @Test
    void publicOnlyRejectsWhenAnyResolvedAddressIsPrivate() {
        NetworkEgressPolicy policy = policyReturning("93.184.216.34", "10.0.0.8");

        assertRejected(policy, "https://gateway.example/v1");
    }

    @Test
    void publicOnlyFailsClosedWhenResolutionFails() {
        NetworkEgressPolicy policy = NetworkEgressPolicy.publicOnly(host -> {
            throw new UnknownHostException(host);
        });

        assertRejected(policy, "https://missing.example/v1");
    }

    @Test
    void literalAddressesDoNotUseTheInjectedResolver() {
        NetworkEgressPolicy policy = NetworkEgressPolicy.publicOnly(host -> {
            throw new AssertionError("literal address must not be resolved: " + host);
        });

        assertRejected(policy, "http://127.0.0.1/v1");
        assertRejected(policy, "http://[::1]/v1");
        assertRejected(policy, "http://2130706433/v1");
    }

    @Test
    void addressClassifierCoversMappedAndTranslationRanges() throws Exception {
        assertFalse(NetworkEgressPolicy.isPublic(
                InetAddress.getByName("::ffff:192.168.1.1")));
        assertFalse(NetworkEgressPolicy.isPublic(
                InetAddress.getByName("64:ff9b::c0a8:101")));
        assertTrue(NetworkEgressPolicy.isPublic(
                InetAddress.getByName("8.8.8.8")));
        assertTrue(NetworkEgressPolicy.isPublic(
                InetAddress.getByName("2606:4700:4700::1111")));
    }

    private static NetworkEgressPolicy policyReturning(String... addresses) {
        return NetworkEgressPolicy.publicOnly(host -> Map.of(
                "gateway.example", toAddresses(addresses),
                "example.com", toAddresses(addresses),
                "missing.example", toAddresses(addresses)
        ).get(host));
    }

    private static InetAddress[] toAddresses(String... values) {
        InetAddress[] addresses = new InetAddress[values.length];
        for (int index = 0; index < values.length; index++) {
            try {
                addresses[index] = InetAddress.getByName(values[index]);
            } catch (UnknownHostException exception) {
                throw new IllegalArgumentException(values[index], exception);
            }
        }
        return addresses;
    }

    private static void assertRejected(NetworkEgressPolicy policy, String uri) {
        ProviderException exception = assertThrows(ProviderException.class,
                () -> policy.check(URI.create(uri)));
        assertEquals("egress-rejected", exception.failure().code());
    }
}
