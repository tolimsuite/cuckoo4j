package cn.tolim.cuckoo4j.contract.error;

/**
 * Raised when a request cannot be turned into a valid generation plan.
 */
public class PlanningException extends CuckooException {

    public PlanningException(String message) {
        super(message);
    }

    public PlanningException(String message, Throwable cause) {
        super(message, cause);
    }
}