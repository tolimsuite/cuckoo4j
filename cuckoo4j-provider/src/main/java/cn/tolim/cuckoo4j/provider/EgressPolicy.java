package cn.tolim.cuckoo4j.provider;

import java.net.URI;

/**
 * Outbound destination policy consulted immediately before every provider HTTP request.
 *
 * <p>The default policy is {@link NetworkEgressPolicy#allowAll()}, which preserves the historical
 * behaviour of supporting local OpenAI-compatible gateways. Applications that must not reach
 * private infrastructure can opt into {@link NetworkEgressPolicy#publicOnly()}. A policy may also
 * request manual redirect handling by returning {@code true} from
 * {@link #requiresRedirectValidation()}; each redirect target is then checked before the next
 * request is sent.</p>
 *
 * <p>Implementations must be thread-safe and should throw a
 * {@link cn.tolim.cuckoo4j.contract.error.ProviderException} with code
 * {@code egress-rejected} when a URI is not permitted.</p>
 */
public interface EgressPolicy {

    /**
     * Validates one URI immediately before a request is sent.
     *
     * @param uri destination URI
     */
    void check(URI uri);

    /**
     * Returns whether the HTTP client must disable automatic redirects and validate every redirect
     * hop separately.
     *
     * @return {@code true} when the caller must handle and validate redirects manually
     */
    default boolean requiresRedirectValidation() {
        return false;
    }
}
