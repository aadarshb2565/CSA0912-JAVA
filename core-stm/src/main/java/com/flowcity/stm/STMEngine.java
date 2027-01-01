package com.flowcity.stm;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;

/**
 * The software transactional memory engine.
 *
 * <p>{@link #execute} runs a block inside an optimistic transaction with capped
 * exponential backoff plus jitter on conflict, up to 8 retries. On the 9th
 * failure it throws {@link YieldException} so the caller defers to the next tick.
 *
 * <p>Two modes:
 * <ul>
 *   <li>STM mode (default): full read/write-set validation, CAS commits, retry
 *       loop with backoff and jitter.</li>
 *   <li>REFERENCE bypass mode ({@code bypass = true}): the block runs directly
 *       with no read/write sets, no validation, and no retries. Abort and retry
 *       counters remain at zero. Suitable for single-threaded deterministic runs.</li>
 * </ul>
 *
 * <p>{@code abortCount} and {@code retryCount} are {@link LongAdder}s exposed for
 * {@link com.flowcity.contract.Metrics} reporting. No {@code synchronized} blocks
 * or {@link java.util.concurrent.locks.ReentrantLock} are used on the hot path;
 * concurrency is controlled entirely through {@link AtomicReference CAS} on the
 * underlying {@link Ref}s and thread-local transaction sets.
 */
public class STMEngine {
    private static final int MAX_RETRIES = 8;
    private static final long BASE_DELAY_NS = 100_000L;      // 100 microseconds
    private static final long CAP_DELAY_NS = 10_000_000L;    // 10 milliseconds

    private boolean bypass;
    private final LongAdder abortCount = new LongAdder();
    private final LongAdder retryCount = new LongAdder();

    public STMEngine() {
        this(false);
    }

    public STMEngine(boolean bypass) {
        this.bypass = bypass;
    }

    public boolean isBypass() {
        return bypass;
    }

    public void setBypass(boolean bypass) {
        this.bypass = bypass;
    }

    /**
     * Executes {@code block} inside an STM transaction.
     *
     * <p>In STM mode, the block runs with a fresh {@link STMTransaction}; after
     * the block returns, the transaction is committed. On
     * {@link STMAbortException}, the engine retries with capped exponential
     * backoff plus jitter, up to {@link #MAX_RETRIES} retries. On the 9th
     * failure it throws {@link YieldException}.
     *
     * <p>In bypass mode, the block runs directly with no read/write sets, no
     * validation, and no retries; abort and retry counters are not incremented.
     *
     * @param block the transaction body; receives a {@link STMTransaction} for
     *              reads and writes
     * @param <T>   the result type
     * @return the block's result
     * @throws YieldException if the transaction exhausts all retries
     */
    @SuppressWarnings("unchecked")
    public <T> T execute(Function<STMTransaction, T> block) throws YieldException {
        if (bypass) {
            // REFERENCE mode: run directly, no STM machinery.
            STMTransaction txn = new STMTransaction();
            return block.apply(txn);
        }

        for (int attempt = 0; ; attempt++) {
            STMTransaction txn = new STMTransaction();
            try {
                T result = block.apply(txn);
                txn.commit();
                return result;
            } catch (STMAbortException e) {
                abortCount.increment();
                if (attempt >= MAX_RETRIES) {
                    throw new YieldException(
                        "STM transaction exhausted " + MAX_RETRIES + " retries");
                }
                retryCount.increment();
                sleepWithJitter(attempt);
            }
        }
    }

    private void sleepWithJitter(int attempt) throws YieldException {
        long base = Math.min(BASE_DELAY_NS << Math.min(attempt, 6), CAP_DELAY_NS);
        long jitter = ThreadLocalRandom.current().nextLong(base + 1);
        long sleepNs = base + jitter;
        try {
            Thread.sleep(sleepNs / 1_000_000L, (int) (sleepNs % 1_000_000L));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new YieldException("Interrupted during STM backoff", e);
        }
    }

    /** Returns the total number of aborted commits (for {@link Metrics}). */
    public long abortCount() {
        return abortCount.sum();
    }

    /** Returns the total number of retries performed (for {@link Metrics}). */
    public long retryCount() {
        return retryCount.sum();
    }
}
