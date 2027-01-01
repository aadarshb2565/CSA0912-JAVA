package com.flowcity.stm;

/**
 * Checked exception thrown by {@link STMEngine#execute} when a transaction has
 * exhausted the maximum retry count (8 retries). The caller defers the work to
 * the next simulation tick instead of spinning.
 */
public class YieldException extends Exception {
    public YieldException(String message) {
        super(message);
    }

    public YieldException(String message, Throwable cause) {
        super(message, cause);
    }
}
