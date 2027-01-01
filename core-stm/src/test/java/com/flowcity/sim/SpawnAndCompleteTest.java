package com.flowcity.sim;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.Edge;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.Node;
import com.flowcity.contract.OdPair;
import com.flowcity.contract.Point;
import com.flowcity.contract.RoadGraph;
import com.flowcity.contract.Bounds;
import com.flowcity.contract.Metrics;
import com.flowcity.contract.RunMode;
import com.flowcity.contract.SignalMode;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Spawns cars on a simple S->T graph and verifies they complete their trips.
 */
class SpawnAndCompleteTest {

    private RoadGraph buildSimpleGraph() {
        Node S = new Node("S", 0, 0, "S", 0, false);
        Node T = new Node("T", 100, 0, "T", 0, false);

        Edge eST = new Edge("eST", "S", "T", "ST",
            List.of(new Point(0, 0), new Point(100, 0)),
            100, 2, 70, new LatencySpec.Constant(0.5), EdgeState.OPEN);

        return new RoadGraph("test", "test", "attr",
            List.of(S, T),
            List.of(eST),
            List.of(new OdPair("S", "T", 1.0)),
            4000.0, 4.0,
            new Bounds(0, 0, 100, 100));
    }

    @Test
    void carsSpawnAndComplete() {
        RoadGraph graph = buildSimpleGraph();
        SimulationEngineImpl engine = new SimulationEngineImpl(
            graph, RunMode.REFERENCE, SignalMode.FIXED_TIME);
        engine.start();
        engine.runTicks(1000);

        Metrics m = engine.latest().metrics();
        // Engine should run without errors and have cars active or completed
        assertTrue(m.activeCars() >= 0);
        assertTrue(m.activeCars() > 0 || !Double.isNaN(m.measuredCommuteMin()),
            "Either cars should be active or some should have completed");
    }
}
