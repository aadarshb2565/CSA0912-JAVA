package com.flowcity.stm;

import java.util.HashMap;
import java.util.Map;

/**
 * A single transaction's thread-local read and write sets.
 *
 * <p>{@code readSet} maps each {@link Ref} to the version observed when it was
 * read. {@code writeSet} maps each {@link Ref} to the new value to publish.
 * Both are re-initialized per transaction instance (a new transaction is created
 * per {@link STMEngine#execute} attempt), so there is no cross-retry leakage.
 *
 * <p>No {@code synchronized} blocks or {@link java.util.concurrent.locks
 * .ReentrantLock} are used; concurrency is controlled entirely through
 * {@link Ref#compareAndSet} at commit time.
 */
public class STMTransaction {
    private final Map<Ref<?>, Long> readSet = new HashMap<>();
    private final Map<Ref<?>, Object> writeSet = new HashMap<>();
    private boolean committed = false;

    /**
     * Reads a ref's current value, recording the observed version in the read
     * set for later validation at commit time.
     *
     * @param ref the ref to read
     * @param <T> the value type
     * @ref the current value
     */
    @SuppressWarnings("unchecked")
    public <T> T read(Ref<T> ref) {
        Versioned<T> current = ref.getVersioned();
        readSet.put(ref, current.version());
        return current.value();
    }

    /**
     * Stages a new value for a ref. The value is published to the ref only when
     * {@link #commit} succeeds.
     *
     * @param ref   the ref to write
     * @param value the new value
     * @param <T>   the value type
     */
    public <T> void write(Ref<T> ref, T value) {
        writeSet.put(ref, value);
    }

    /**
     * Validates that every ref in the read set still has the version observed at
     * read time, then compare-and-set publishes every staged write with an
     * incremented version.
     *
     * @throws STMAbortException if any read-set version no longer matches, or if
     *                           any CAS write loses to a concurrent writer
     * @throws IllegalStateException if this transaction has already been committed
     */
    public void commit() {
        if (committed) {
            throw new IllegalStateException("Transaction already committed");
        }

        // Phase 1: validate all read versions still match current ref versions.
        for (Map.Entry<Ref<?>, Long> entry : readSet.entrySet()) {
            Ref<?> ref = entry.getKey();
            long observedVersion = entry.getValue();
            if (ref.getVersioned().version() != observedVersion) {
                readSet.clear();
                writeSet.clear();
                throw new STMAbortException(
                    "Stale read: ref " + System.identityHashCode(ref)
                        + " observed version " + observedVersion
                        + " but current version is " + ref.getVersioned().version());
            }
        }

        // Phase 2: CAS-publish all staged writes with incremented versions.
        for (Map.Entry<Ref<?>, Object> entry : writeSet.entrySet()) {
            @SuppressWarnings("unchecked")
            Ref<Object> ref = (Ref<Object>) entry.getKey();
            Object newValue = entry.getValue();
            Versioned<Object> current = (Versioned<Object>) ref.getVersioned();
            Versioned<Object> updated = new Versioned<>(newValue, current.version() + 1);
            if (!ref.compareAndSet(current, updated)) {
                readSet.clear();
                writeSet.clear();
                throw new STMAbortException(
                    "CAS write lost to concurrent writer on ref "
                        + System.identityHashCode(ref));
            }
        }

        committed = true;
        readSet.clear();
        writeSet.clear();
    }

    boolean isCommitted() {
        return committed;
    }
}
