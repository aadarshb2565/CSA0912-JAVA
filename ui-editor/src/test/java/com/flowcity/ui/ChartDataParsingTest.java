package com.flowcity.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.RoadGraph;
import com.flowcity.headless.RoadGraphLoader;
import com.flowcity.analysis.DemandSweep;

import org.junit.jupiter.api.Test;

/**
 * Tests for DemandSweep chart data mapping: verifies that SweepResult
 * correctly maps to chart coordinates (demand on X, minutes on Y).
 */
class ChartDataParsingTest {

    private RoadGraph loadBraess() {
        return new RoadGraphLoader().load("braess");
    }

    @Test
    void sweepPointsHaveValidCoordinates() {
        RoadGraph graph = loadBraess();
        DemandSweep.SweepResult result = DemandSweep.sweep(graph, "VW");

        assertNotNull(result);
        assertNotNull(result.points());
        assertTrue(result.points().size() > 10, "Should have multiple sweep points");

        // Check first point (demand = 400)
        DemandSweep.SweepPoint first = result.points().get(0);
        assertEquals(400.0, first.demand(), 0.001);

        // Check last point (demand <= 8000, may not be exactly 8000 due to step)
        DemandSweep.SweepPoint last = result.points().get(result.points().size() - 1);
        assertTrue(last.demand() <= 8000.0, "Last demand should not exceed 8000: " + last.demand());
        assertTrue(last.demand() > 7000.0, "Last demand should be near 8000: " + last.demand());

        // All demands should be within [400, 8000]
        for (var p : result.points()) {
            assertTrue(p.demand() >= 400.0 && p.demand() <= 8000.0,
                "Demand out of range: " + p.demand());
        }
    }

    @Test
    void paradoxWindowBoundsAreValid() {
        RoadGraph graph = loadBraess();
        DemandSweep.SweepResult result = DemandSweep.sweep(graph, "VW");

        // With Linear(150), removing VW should create a paradox window
        assertNotNull(result.paradoxWindowLow(),
            "Should find paradox window low bound");
        assertNotNull(result.paradoxWindowHigh(),
            "Should find paradox window high bound");
        assertTrue(result.paradoxWindowLow() <= result.paradoxWindowHigh(),
            "Paradox window low should be <= high");

        // Both bounds should be within demand range
        assertTrue(result.paradoxWindowLow() >= 400.0 && result.paradoxWindowLow() <= 8000.0);
        assertTrue(result.paradoxWindowHigh() >= 400.0 && result.paradoxWindowHigh() <= 8000.0);
    }

    @Test
    void chartCoordinateMapping() {
        RoadGraph graph = loadBraess();
        DemandSweep.SweepResult result = DemandSweep.sweep(graph, "VW");

        // Verify that demand values map linearly to [0, 1] chart X coordinate
        double minD = result.points().get(0).demand();
        double maxD = result.points().get(result.points().size() - 1).demand();

        for (var p : result.points()) {
            double xNorm = (p.demand() - minD) / (maxD - minD);
            assertTrue(xNorm >= 0.0 && xNorm <= 1.0,
                "Normalized X coordinate out of [0,1]: " + xNorm);
        }

        // Verify that cost values are positive (for Y coordinate mapping)
        for (var p : result.points()) {
            if (!Double.isNaN(p.withEdge())) {
                assertTrue(p.withEdge() > 0, "With edge cost should be positive");
            }
            if (!Double.isNaN(p.withoutEdge())) {
                assertTrue(p.withoutEdge() > 0, "Without edge cost should be positive");
            }
        }
    }
}
