package com.flowcity.contract;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

/**
 * Fast test asserting the documented sentinel values construct successfully.
 *
 * <ul>
 *   <li>{@link Metrics}: every {@code double} component may be {@code Double#NaN}
 *       ("not yet measurable" pre-warm-up).</li>
 *   <li>{@link EdgeSnap}: {@code latencyMin} may be {@link Double#POSITIVE_INFINITY}
 *       for a {@link EdgeState#REMOVED} edge.</li>
 *   <li>{@link CarSnap}: {@code edgeId} and {@code parkedNodeId} accept {@code null};
 *       {@code hop} and {@code parkSlot} accept {@code -1}.</li>
 * </ul>
 */
class SentinelContractTest {

    @Test
    void metricsAllowsAllNaN() {
        Metrics m = assertDoesNotThrow(() -> new Metrics(
            Double.NaN, Double.NaN, Double.NaN, false, 0L, Double.NaN, 0L,
            Double.NaN, 0, 0, false
        ));
        assertTrue(Double.isNaN(m.measuredCommuteMin()));
        assertTrue(Double.isNaN(m.throughputVph()));
        assertTrue(Double.isNaN(m.relativeGapPct()));
        assertTrue(Double.isNaN(m.abortsPerSec()));
        assertTrue(Double.isNaN(m.tickP95Ms()));
        assertEquals(false, m.equilibrium());
        assertEquals(false, m.saturated());
    }

    @Test
    void edgeSnapAllowsPositiveInfinityLatencyWhenRemoved() {
        EdgeSnap e = assertDoesNotThrow(() -> new EdgeSnap(
            "e1", EdgeState.REMOVED, Double.POSITIVE_INFINITY, 0, 0.0,
            0, Double.POSITIVE_INFINITY
        ));
        assertEquals(EdgeState.REMOVED, e.state());
        assertEquals(Double.POSITIVE_INFINITY, e.latencyMin());
        assertEquals(Double.POSITIVE_INFINITY, e.flowVph());
    }

    @Test
    void carSnapAllowsNullEdgeIdWhenParked() {
        CarSnap c = assertDoesNotThrow(() -> new CarSnap(
            1, null, 0, 0.0, 0.0, 0.0, CarState.PARKED, 0, 0, -1, "S", -1
        ));
        assertNull(c.edgeId());
        assertEquals(CarState.PARKED, c.state());
        assertEquals("S", c.parkedNodeId());
        assertEquals(-1, c.hop());
        assertEquals(-1, c.parkSlot());
    }

    @Test
    void carSnapAllowsNullParkedNodeIdWhenDriving() {
        CarSnap c = assertDoesNotThrow(() -> new CarSnap(
            2, "e1", 0, 0.0, 10.0, 5.0, CarState.DRIVING, 0, 0, -1, null, -1
        ));
        assertEquals("e1", c.edgeId());
        assertEquals(CarState.DRIVING, c.state());
        assertNull(c.parkedNodeId());
        assertEquals(-1, c.hop());
        assertEquals(-1, c.parkSlot());
    }
}
