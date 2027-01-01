package com.flowcity.stm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * In REFERENCE bypass mode ({@code bypass = true}), multiple threads write the
 * same {@link Ref} without coordination (single-threaded deterministic
 * simulation). No read/write-set validation occurs, so no aborts are raised and
 * the engine's {@code abortCount} remains 0.
 */
class BypassDeterminismTest {

    @Test
    void bypassModeNeverAborts() throws Exception {
        Ref<Integer> ref = new Ref<>(0);
        STMEngine engine = new STMEngine();
        engine.setBypass(true);
        int iterations = 500;

        Thread t1 = new Thread(() -> {
            for (int i = 0; i < iterations; i++) {
                try {
                    engine.execute(txn -> {
                        txn.write(ref, txn.read(ref) + 1);
                        return null;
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
                        txn.write(ref, txn.read(ref) + 1);
                        return null;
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

        assertEquals(0L, engine.abortCount(), "Bypass mode must not record any aborts");
        assertTrue(engine.retryCount() == 0, "Bypass mode must not perform any retries");
    }
}
