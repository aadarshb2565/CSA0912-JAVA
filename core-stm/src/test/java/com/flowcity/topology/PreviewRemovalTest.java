package com.flowcity.topology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.RunMode;
import com.flowcity.contract.SignalMode;
import com.flowcity.headless.RoadGraphLoader;
import com.flowcity.sim.SimulationEngineImpl;

import org.junit.jupiter.api.Test;

/**
 * Verify ImpactPreview returns correct counts for edge removal.
 */
class PreviewRemovalTest {

    @Test
    void previewRemovalReportsCounts() {
        RoadGraphLoader loader = new RoadGraphLoader();
        com.flowcity.contract.RoadGraph graph = loader.load("braess");

        SimulationEngineImpl engine = new SimulationEngineImpl(
            graph, RunMode.REFERENCE, SignalMode.FIXED_TIME);
        engine.start();

        // Spawn some cars first
        engine.runTicks(100);

        // Preview removal of VW
        com.flowcity.contract.ImpactPreview preview = engine.previewRemoval("VW");

        engine.stop();

        assertTrue(preview.onEdgeCount() >= 0, "onEdgeCount should be non-negative");
        assertTrue(preview.affectedRoutes() >= 0, "affectedRoutes should be non-negative");
        assertTrue(preview.predictedStranded() >= 0, "predictedStranded should be non-negative");

        // VW removal should not strand anyone (S->T still reachable via SV->VT or SW->WT)
        assertEquals(0, preview.predictedStranded(),
            "Removing VW should not strand cars (alternate paths exist)");
    }
}
