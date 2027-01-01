package com.flowcity.stm;

/**
 * Thrown when a transaction's commit-time validation fails: a version observed
 * at read time no longer matches the ref's current version, or a compare-and-set
 * write lost to a concurrent writer.
 *
 * <p>{@link STMEngine} catches this and retries with capped exponential backoff.
 */
public class STMAbortException extends RuntimeException {
    public STMAbortException(String message) {
        super(message);
    }

    public STMAbortException(String message, Throwable cause) {
        super(message, cause);
    }
}
