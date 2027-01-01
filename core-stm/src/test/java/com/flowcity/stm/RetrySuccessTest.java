package com.flowcity.stm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * After a conflicting transaction commits, a new transaction against the same
 * ref succeeds. The initially-stale transaction aborts; the retried one does not.
 */
class RetrySuccessTest {

    @Test
    void transactionSucceedsAfterConflictResolves() throws Exception {
        Ref<Integer> ref = new Ref<>(0);
        STMEngine engine = new STMEngine();

        // Manually create the conflict: txnA reads version 0.
        STMTransaction txnA = new STMTransaction();
        assertEquals(0, txnA.read(ref));

        // Conflicting writer commits, bumping ref to version 1.
        STMTransaction txnB = new STMTransaction();
        txnB.write(ref, 1);
        txnB.commit();

        // txnA's commit aborts due to the stale read.
        assertThrows(STMAbortException.class, txnA::commit);

        // Once the conflicting writer has finished, a fresh transaction succeeds.
        Integer result = engine.execute(txn -> {
            txn.write(ref, 2);
            return 2;
        });
        assertEquals(2, result);
        assertEquals(2, ref.deref());
    }
}
