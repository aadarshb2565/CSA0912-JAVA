package com.flowcity.analysis;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.RoadGraph;
import com.flowcity.headless.RoadGraphLoader;

import org.junit.jupiter.api.Test;

/**
 * Demand sweep paradox window test.
 */
class DemandSweepWindowTest {

    @Test
    void sweepFindsParadoxWindow() {
        RoadGraph graph = new RoadGraphLoader().load("braess");
        DemandSweep.SweepResult result = DemandSweep.sweep(graph, "VW");

        assertNotNull(result.paradoxWindowLow(),
            "Should find a paradox window low bound");
        assertNotNull(result.paradoxWindowHigh(),
            "Should find a paradox window high bound");
        assertTrue(result.paradoxWindowLow() <= result.paradoxWindowHigh(),
            "Paradox window low should be <= high");
        assertTrue(result.points().size() > 10,
            "Should have multiple sweep points");
    }
}
