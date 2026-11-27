package cn.tolim.cuckoo4j.provider;

/**
 * Developer-supplied SPI that resolves named secrets at request time.
 *
 * <p>Applications can back this interface with an environment variable, a vault client, a key
 * management service or any other secret store. The adapter resolves the secret every time it
 * builds request headers so rotated credentials are picked up without recreating the provider.</p>
 *
 * <p>Implementations should throw a runtime exception when a secret cannot be resolved. The
 * adapter maps such failures to an authentication error and deliberately omits the underlying
 * exception message so a secret value can never leak into an error.</p>
 */
@FunctionalInterface
public interface SecretProvider {

    /**
     * Resolves a secret by name.
     *
     * @param secretName developer-supplied secret name, never blank
     * @return the secret value, must not be blank
     */
    String resolve(String secretName);
}