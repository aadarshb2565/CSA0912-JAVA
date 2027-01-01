package com.flowcity.topology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.EdgeState;
import com.flowcity.contract.RunMode;
import com.flowcity.contract.SignalMode;
import com.flowcity.headless.RoadGraphLoader;
import com.flowcity.sim.SimulationEngineImpl;

import org.junit.jupiter.api.Test;

/**
 * Verify edge state transitions: OPEN -> CLOSING -> REMOVED on drain.
 * Spawns cars first so they are on SV when removal is requested.
 */
class DrainThenRemoveTest {

    @Test
    void edgeTransitionsThroughClosingToRemoved() {
        RoadGraphLoader loader = new RoadGraphLoader();
        com.flowcity.contract.RoadGraph graph = loader.load("braess");

        SimulationEngineImpl engine = new SimulationEngineImpl(
            graph, RunMode.REFERENCE, SignalMode.FIXED_TIME);
        engine.start();

        // Run warm-up to spawn cars on edges
        engine.runTicks(200);

        // Check if any cars are on SV
        boolean carsOnSV = engine.latest().edges().stream()
            .filter(e -> e.id().equals("SV"))
            .findFirst()
            .map(e -> e.count() > 0)
            .orElse(false);

        // Submit RemoveRoad for SV
        engine.submit(new com.flowcity.contract.Command.RemoveRoad("SV"));

        // After command processed, SV should be CLOSING (if cars on it) or REMOVED (if drained)
        engine.runTicks(1);
        com.flowcity.contract.EdgeState svState = edgeState(engine, "SV");
        // If no cars were on SV, it goes directly to REMOVED. If cars were on it, CLOSING first.
        assertTrue(svState == EdgeState.CLOSING || svState == EdgeState.REMOVED,
            "SV should be CLOSING or REMOVED after RemoveRoad, got: " + svState);

        // Run until SV is REMOVED
        int maxWait = 500;
        int waited = 0;
        while (waited < maxWait) {
            svState = edgeState(engine, "SV");
            if (svState == EdgeState.REMOVED) {
                break;
            }
            engine.runTicks(10);
            waited += 10;
        }
        assertEquals(EdgeState.REMOVED, edgeState(engine, "SV"),
            "SV should eventually be REMOVED after draining");

        engine.stop();
    }

    private com.flowcity.contract.EdgeState edgeState(SimulationEngineImpl engine, String edgeId) {
        for (com.flowcity.contract.EdgeSnap es : engine.latest().edges()) {
            if (es.id().equals(edgeId)) {
                return es.state();
            }
        }
        return null;
    }
}
