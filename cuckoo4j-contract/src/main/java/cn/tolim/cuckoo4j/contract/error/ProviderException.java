package cn.tolim.cuckoo4j.contract.error;

import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;

/**
 * Raised when a provider rejects a request, fails asynchronously or cannot be reached.
 */
public class ProviderException extends CuckooException {

    private final ProviderFailure failure;

    public ProviderException(ProviderFailure failure) {
        super(failure.message());
        this.failure = failure;
    }

    public ProviderException(ProviderFailure failure, Throwable cause) {
        super(failure.message(), cause);
        this.failure = failure;
    }

    public ProviderFailure failure() {
        return failure;
    }

    public boolean retryable() {
        return failure.retryable();
    }
}