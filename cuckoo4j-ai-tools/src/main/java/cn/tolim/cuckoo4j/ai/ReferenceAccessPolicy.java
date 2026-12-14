package cn.tolim.cuckoo4j.ai;

import cn.tolim.cuckoo4j.contract.intent.MediaReference;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Validates references supplied through an agent tool before they reach a provider.
 *
 * <p>Agent output is untrusted input. A model that can choose arbitrary {@code file:} references
 * could ask the application to read a local secret and upload it to the generation provider, and
 * a public-looking HTTP URI can target loopback or private infrastructure. Tool adapters therefore
 * default to {@link #remoteOnly()} and applications must opt in explicitly before local references
 * are accepted.</p>
 */
@FunctionalInterface
public interface ReferenceAccessPolicy {

    /**
     * Validates one reference.
     *
     * @param reference reference parsed from tool options
     * @throws IllegalArgumentException when the reference is not allowed
     */
    void check(MediaReference reference);

    /**
     * Allows only provider-fetchable HTTP(S) references.
     *
     * <p>This policy rejects credentials embedded in the URI, local host names, and literal
     * loopback, private, link-local, multicast, unspecified and reserved IP addresses. DNS names
     * are not resolved here because a host can change its address after validation; applications
     * that need stronger SSRF protection should also use a host allowlist and enforce network
     * egress controls at the HTTP client or proxy.</p>
     *
     * @return a fail-closed policy suitable for tool-supplied options
     */
    static ReferenceAccessPolicy remoteOnly() {
        return remoteOnly(Set.of());
    }

    /**
     * Allows provider-fetchable HTTP(S) references from the supplied hosts only.
     *
     * <p>Host matching is case-insensitive. An entry beginning with {@code *.} matches the bare
     * suffix and every subdomain. The public-address checks from {@link #remoteOnly()} still
     * apply.</p>
     *
     * @param allowedHosts host allowlist; empty means any public HTTP(S) host
     * @return a fail-closed policy suitable for tool-supplied options
     * @throws IllegalArgumentException when the allowlist contains a null or blank entry
     */
    static ReferenceAccessPolicy remoteOnly(Set<String> allowedHosts) {
        Set<String> hosts = normalizeHosts(allowedHosts);
        return reference -> {
            Objects.requireNonNull(reference, "reference");
            URI location = reference.location();
            String scheme = location.getScheme() == null
                    ? ""
                    : location.getScheme().toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                throw new IllegalArgumentException("Reference " + reference.id()
                        + " must use an http or https URI; local and custom schemes require an "
                        + "explicit ReferenceAccessPolicy");
            }
            if (location.getRawUserInfo() != null) {
                throw new IllegalArgumentException("Reference " + reference.id()
                        + " must not contain user credentials");
            }
            String host = location.getHost();
            if (host == null || host.isBlank()) {
                throw new IllegalArgumentException(
                        "Reference " + reference.id() + " must contain a host");
            }
            String normalizedHost = normalizeHost(host);
            if (isLocalHostName(normalizedHost)) {
                throw new IllegalArgumentException("Reference " + reference.id()
                        + " points to a local host");
            }
            if (isNonPublicLiteral(normalizedHost)) {
                throw new IllegalArgumentException("Reference " + reference.id()
                        + " points to a non-public IP address");
            }
            if (!hosts.isEmpty() && hosts.stream().noneMatch(
                    pattern -> matchesHost(normalizedHost, pattern))) {
                throw new IllegalArgumentException("Reference " + reference.id()
                        + " host '" + normalizedHost + "' is not in the allowed host list");
            }
        };
    }

    /**
     * Allows every URI scheme, including local {@code file:} references.
     *
     * <p>Only use this when the agent and its tool arguments are trusted, or when a custom policy
     * has already restricted the reachable files and hosts.</p>
     *
     * @return a policy that performs no checks
     */
    static ReferenceAccessPolicy allowAll() {
        return reference -> Objects.requireNonNull(reference, "reference");
    }

    private static Set<String> normalizeHosts(Set<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(
                        "allowedHosts must not contain null or blank entries");
            }
            normalized.add(value.trim().toLowerCase(Locale.ROOT));
        }
        return Collections.unmodifiableSet(normalized);
    }

    private static String normalizeHost(String host) {
        String value = host.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        while (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static boolean isLocalHostName(String host) {
        return "localhost".equals(host)
                || host.endsWith(".localhost")
                || host.endsWith(".local")
                || host.endsWith(".internal")
                || "home.arpa".equals(host)
                || host.endsWith(".home.arpa");
    }

    private static boolean isNonPublicLiteral(String host) {
        if (host.contains("%")) {
            return true;
        }
        if (!host.contains(":")
                && !host.matches("(?i)(?:0x[0-9a-f]+|[0-9]+)(?:\\.(?:0x[0-9a-f]+|[0-9]+))*")) {
            return false;
        }
        try {
            return isNonPublic(InetAddress.getByName(host));
        } catch (UnknownHostException exception) {
            return true;
        }
    }

    private static boolean isNonPublic(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            return isNonPublicIpv4(bytes, 0);
        }
        if (bytes.length != 16) {
            return true;
        }
        if ((bytes[0] & 0xFE) == 0xFC) {
            return true;
        }
        boolean ipv4Mapped = true;
        for (int index = 0; index < 10; index++) {
            if (bytes[index] != 0) {
                ipv4Mapped = false;
                break;
            }
        }
        ipv4Mapped = ipv4Mapped
                && (bytes[10] & 0xFF) == 0xFF
                && (bytes[11] & 0xFF) == 0xFF;
        return ipv4Mapped ? isNonPublicIpv4(bytes, 12) : false;
    }

    private static boolean isNonPublicIpv4(byte[] bytes, int offset) {
        int first = bytes[offset] & 0xFF;
        int second = bytes[offset + 1] & 0xFF;
        return first == 0
                || first >= 224
                || (first == 100 && second >= 64 && second <= 127)
                || (first == 198 && (second == 18 || second == 19));
    }

    private static boolean matchesHost(String host, String pattern) {
        if (!pattern.startsWith("*.")) {
            return host.equals(pattern);
        }
        String suffix = pattern.substring(2);
        return host.equals(suffix) || host.endsWith("." + suffix);
    }
}
