package com.flowcity.stm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Txn A reads a {@link Ref}; txn B writes and commits; txn A then attempts to
 * commit with its now-stale read version and must throw {@link STMAbortException}.
 */
class StaleReadAbortTest {

    @Test
    void staleReadCausesCommitAbort() {
        Ref<Integer> ref = new Ref<>(0);

        // Txn A reads the ref at version 0.
        STMTransaction txnA = new STMTransaction();
        Integer observed = txnA.read(ref);
        assertEquals(0, observed);

        // Txn B writes and commits, bumping the ref to version 1.
        STMTransaction txnB = new STMTransaction();
        txnB.write(ref, 42);
        txnB.commit();
        assertEquals(42, ref.deref());

        // Txn A's read version is now stale: commit must abort.
        assertThrows(STMAbortException.class, txnA::commit);
    }
}
