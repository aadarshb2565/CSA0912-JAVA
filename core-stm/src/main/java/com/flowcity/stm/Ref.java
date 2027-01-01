package com.flowcity.stm;

import java.util.concurrent.atomic.AtomicReference;

/**
 * A transactional reference: an {@link AtomicReference} of {@link Versioned}.
 *
 * <p>Provides {@link #deref()} for non-transactional reads and version-aware
 * accessors used by {@link STMTransaction} to perform optimistic reads and
 * compare-and-set writes. All state transitions go through {@link
 * AtomicReference#compareAndSet}, so no locks are required on the hot path.
 *
 * @param <T> the value type
 */
public class Ref<T> {
    private final AtomicReference<Versioned<T>> ref;

    public Ref(T initialValue) {
        this.ref = new AtomicReference<>(new Versioned<>(initialValue, 0L));
    }

    /**
     * Non-transactional read: returns the current value without recording a
     * read-set entry. Safe for lock-free observation outside a transaction.
     */
    public T deref() {
        return ref.get().value();
    }

    /**
     * Returns the current {@link Versioned} (value + version), used by
     * {@link STMTransaction#read} to record the observed version.
     */
    public Versioned<T> getVersioned() {
        return ref.get();
    }

    /**
     * Atomically replaces the current versioned value if it matches {@code
     * expect}. Used by {@link STMTransaction#commit} to publish writes.
     */
    public boolean compareAndSet(Versioned<T> expect, Versioned<T> update) {
        return ref.compareAndSet(expect, update);
    }

    void set(Versioned<T> versioned) {
        ref.set(versioned);
    }
}
