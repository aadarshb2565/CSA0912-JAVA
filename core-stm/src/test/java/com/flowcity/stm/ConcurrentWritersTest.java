package com.flowcity.stm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Two threads repeatedly increment the same {@link Ref} via
 * {@link STMEngine#execute}. Under contention the optimistic CAS commits will
 * conflict, producing aborts; the final value must still equal the total number
 * of increments and {@code abortCount} must be greater than zero.
 */
class ConcurrentWritersTest {

    @Test
    void concurrentWritersProduceCorrectFinalValueAndAborts() throws Exception {
        Ref<Integer> ref = new Ref<>(0);
        STMEngine engine = new STMEngine();
        int iterations = 1000;

        Thread t1 = new Thread(() -> {
            for (int i = 0; i < iterations; i++) {
                try {
                    engine.execute(txn -> {
                        Integer v = txn.read(ref);
                        txn.write(ref, v + 1);
                        return v;
                    });
                } catch (YieldException e) {
                    throw new RuntimeException(e);
                }
            }
        });

        Thread t2 = new Thread(() -> {
            for (int i = 0; i < iterations; i++) {
                try {
                    engine.execute(txn -> {
                        Integer v = txn.read(ref);
                        txn.write(ref, v + 1);
                        return v;
                    });
                } catch (YieldException e) {
                    throw new RuntimeException(e);
                }
            }
        });

        t1.start();
        t2.start();
        t1.join();
        t2.join();

        assertEquals(iterations * 2, ref.deref(), "Final value must equal total increments");
        assertTrue(engine.abortCount() > 0, "Expected aborts > 0 under writer contention");
    }
}
