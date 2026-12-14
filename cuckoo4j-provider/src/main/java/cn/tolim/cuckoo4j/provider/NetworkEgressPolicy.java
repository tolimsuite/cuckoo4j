package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * Network-address policy for provider HTTP egress.
 *
 * <p>{@link #allowAll()} accepts every HTTP(S) destination and is the default for compatibility
 * with local gateways. {@link #publicOnly()} rejects URL credentials, non-HTTP(S) schemes,
 * local host names and any host that resolves to a loopback, private, link-local, multicast,
 * documentation or otherwise reserved address.</p>
 *
 * <p>DNS is resolved before each request and every redirect hop. The Java
 * {@link java.net.http.HttpClient} resolves the host again when it opens the TCP connection, so
 * this check cannot pin the validated address to that connection. It narrows DNS-rebinding
 * exposure but does not eliminate it. A controlled egress proxy or firewall remains the strongest
 * deployment control for hostile DNS.</p>
 */
public final class NetworkEgressPolicy implements EgressPolicy {

    /**
     * Resolves a host name to its current addresses.
     */
    @FunctionalInterface
    public interface HostResolver {

        /**
         * Resolves every address currently published for a host.
         *
         * @param host host name without brackets
         * @return resolved addresses, must not be empty
         * @throws UnknownHostException when the host cannot be resolved
         */
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private static final NetworkEgressPolicy ALLOW_ALL = new NetworkEgressPolicy(false,
            InetAddress::getAllByName);
    private static final NetworkEgressPolicy PUBLIC_ONLY = new NetworkEgressPolicy(true,
            InetAddress::getAllByName);

    private final boolean publicOnly;
    private final HostResolver resolver;

    private NetworkEgressPolicy(boolean publicOnly, HostResolver resolver) {
        this.publicOnly = publicOnly;
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    /**
     * Returns the permissive default policy.
     *
     * @return a policy that accepts every destination
     */
    public static NetworkEgressPolicy allowAll() {
        return ALLOW_ALL;
    }

    /**
     * Returns a policy that only accepts globally routable HTTP(S) destinations.
     *
     * @return public-only policy using the JDK DNS resolver
     */
    public static NetworkEgressPolicy publicOnly() {
        return PUBLIC_ONLY;
    }

    /**
     * Returns a public-only policy using a caller-supplied resolver, primarily for deterministic
     * tests or custom DNS infrastructure.
     *
     * @param resolver resolver used before every request
     * @return public-only policy
     */
    public static NetworkEgressPolicy publicOnly(HostResolver resolver) {
        return new NetworkEgressPolicy(true, Objects.requireNonNull(resolver, "resolver"));
    }

    /**
     * @return {@code true} when this policy restricts destinations
     */
    public boolean isPublicOnly() {
        return publicOnly;
    }

    @Override
    public boolean requiresRedirectValidation() {
        return publicOnly;
    }

    @Override
    public void check(URI uri) {
        if (!publicOnly) {
            return;
        }
        Objects.requireNonNull(uri, "uri");
        String scheme = uri.getScheme();
        if (scheme == null
                || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw rejected("scheme '" + DownloadPolicy.safeScheme(scheme) + "' is not allowed");
        }
        if (uri.getRawUserInfo() != null) {
            throw rejected("URL credentials are not allowed");
        }
        String host = normalizedHost(uri);
        if (isLocalName(host)) {
            throw rejected("local host name '" + host + "' is not allowed");
        }
        InetAddress[] addresses;
        try {
            addresses = numericLiteral(host)
                    ? new InetAddress[] {InetAddress.getByName(host)}
                    : resolver.resolve(host);
        } catch (UnknownHostException exception) {
            throw rejected("host '" + host + "' could not be resolved");
        } catch (RuntimeException exception) {
            throw rejected("host '" + host + "' could not be resolved");
        }
        if (addresses == null || addresses.length == 0) {
            throw rejected("host '" + host + "' resolved to no addresses");
        }
        for (InetAddress address : addresses) {
            if (address == null || !isPublic(address)) {
                throw rejected("host '" + host + "' resolved to non-public address "
                        + addressText(address));
            }
        }
    }

    private static boolean numericLiteral(String host) {
        if (host.indexOf(':') >= 0
                || host.startsWith("0x") || host.startsWith("0X")) {
            return true;
        }
        if (host.isEmpty()) {
            return false;
        }
        for (int index = 0; index < host.length(); index++) {
            char value = host.charAt(index);
            if ((value < '0' || value > '9') && value != '.') {
                return false;
            }
        }
        return true;
    }

    private static String normalizedHost(URI uri) {
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw rejected("URI must contain a host");
        }
        String normalized = host.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.contains("%")) {
            throw rejected("scoped IPv6 addresses are not allowed");
        }
        return normalized;
    }

    private static boolean isLocalName(String host) {
        return host.equals("localhost")
                || host.endsWith(".localhost")
                || host.endsWith(".local")
                || host.endsWith(".internal")
                || host.equals("home.arpa")
                || host.endsWith(".home.arpa");
    }

    /**
     * Returns whether an address is globally routable.
     *
     * <p>The check intentionally rejects documentation, benchmark, carrier-grade NAT and
     * translation ranges in addition to the JDK's built-in loopback, site-local, link-local and
     * multicast predicates.</p>
     *
     * @param address address to classify
     * @return {@code true} only for a public unicast address
     */
    public static boolean isPublic(InetAddress address) {
        Objects.requireNonNull(address, "address");
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return false;
        }
        if (address instanceof Inet4Address) {
            return isPublicIpv4(address.getAddress());
        }
        byte[] bytes = address.getAddress();
        if (bytes.length != 16) {
            return false;
        }
        if (isIpv4Mapped(bytes)) {
            return isPublicIpv4(Arrays.copyOfRange(bytes, 12, 16));
        }
        if (isIpv4Compatible(bytes)) {
            return false;
        }
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        if ((first & 0xfe) == 0xfc) {
            return false;
        }
        if (first == 0x20 && second == 0x01
                && (bytes[2] & 0xff) == 0x0d && (bytes[3] & 0xff) == 0xb8) {
            return false;
        }
        if (first == 0x20 && second == 0x01 && (bytes[2] & 0xff) == 0x00) {
            return false;
        }
        if (first == 0x00 && second == 0x64
                && (bytes[2] & 0xff) == 0xff && (bytes[3] & 0xff) == 0x9b) {
            return false;
        }
        if (first == 0x20 && second == 0x02) {
            return false;
        }
        return true;
    }

    private static boolean isIpv4Mapped(byte[] bytes) {
        for (int index = 0; index < 10; index++) {
            if (bytes[index] != 0) {
                return false;
            }
        }
        return (bytes[10] & 0xff) == 0xff && (bytes[11] & 0xff) == 0xff;
    }

    private static boolean isIpv4Compatible(byte[] bytes) {
        for (int index = 0; index < 12; index++) {
            if (bytes[index] != 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean isPublicIpv4(byte[] bytes) {
        if (bytes.length != 4) {
            return false;
        }
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        int third = bytes[2] & 0xff;
        if (first == 0 || first == 10 || first == 127) {
            return false;
        }
        if (first == 100 && second >= 64 && second <= 127) {
            return false;
        }
        if (first == 169 && second == 254) {
            return false;
        }
        if (first == 172 && second >= 16 && second <= 31) {
            return false;
        }
        if (first == 192 && second == 0 && (third == 0 || third == 2)) {
            return false;
        }
        if (first == 192 && second == 88 && third == 99) {
            return false;
        }
        if (first == 192 && second == 168) {
            return false;
        }
        if (first == 198 && (second == 18 || second == 19)) {
            return false;
        }
        if (first == 198 && second == 51 && third == 100) {
            return false;
        }
        if (first == 203 && second == 0 && third == 113) {
            return false;
        }
        if (first >= 224) {
            return false;
        }
        return true;
    }

    private static String addressText(InetAddress address) {
        if (address == null) {
            return "<unknown>";
        }
        return address.getHostAddress();
    }

    private static ProviderException rejected(String detail) {
        return new ProviderException(ProviderFailure.of(
                ProviderFailure.Category.INVALID_REQUEST, "egress-rejected",
                "Destination rejected: " + detail));
    }
}
