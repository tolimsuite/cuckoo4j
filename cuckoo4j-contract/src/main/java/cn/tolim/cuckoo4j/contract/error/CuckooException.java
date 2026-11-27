package cn.tolim.cuckoo4j.contract.error;

/**
 * Base unchecked exception for cuckoo4j.
 */
public class CuckooException extends RuntimeException {

    public CuckooException(String message) {
        super(message);
    }

    public CuckooException(String message, Throwable cause) {
        super(message, cause);
    }
}