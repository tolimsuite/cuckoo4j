package cn.tolim.cuckoo4j.contract.error;

/**
 * Raised when local video, audio or image post-processing fails.
 */
public class MediaProcessingException extends CuckooException {

    public MediaProcessingException(String message) {
        super(message);
    }

    public MediaProcessingException(String message, Throwable cause) {
        super(message, cause);
    }
}