package cn.tolim.cuckoo4j.provider;

import java.net.URI;

/**
 * Developer-supplied SPI that publishes a local asset and returns a provider-reachable URL.
 *
 * <p>Some protocols accept references only as URLs. When such a request contains a local
 * {@code file:} reference, the adapter asks the configured uploader to publish it. The adapter
 * intentionally ships no object-storage implementation: applications decide whether assets live in
 * S3, OSS, a CDN, a signed local endpoint or any other store.</p>
 *
 * <p>Implementations must return an absolute {@code http:} or {@code https:} URI that the provider
 * can fetch. The returned URI is checked against the configured {@link DownloadPolicy} before it is
 * used.</p>
 */
@FunctionalInterface
public interface AssetUploader {

    /**
     * Publishes a local asset for remote consumption.
     *
     * @param localFile   absolute {@code file:} URI of the asset to publish
     * @param contentType MIME type declared by the request, never blank
     * @param providerId  provider identifier supplied by the configuration
     * @return an absolute {@code http:} or {@code https:} URI reachable by the provider
     */
    URI upload(URI localFile, String contentType, String providerId);
}