package com.flowcity.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.Edge;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.Metrics;
import com.flowcity.contract.Node;
import com.flowcity.contract.OdPair;
import com.flowcity.contract.Point;
import com.flowcity.contract.RoadGraph;
import com.flowcity.contract.Bounds;
import com.flowcity.contract.RunMode;
import com.flowcity.contract.SignalMode;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies REFERENCE mode is deterministic: same seed, same inputs -> same outputs.
 */
class ReferenceDeterminismTest {

    private RoadGraph buildGraph() {
        Node S = new Node("S", 0, 0, "S", 0, false);
        Node T = new Node("T", 100, 0, "T", 0, false);
        Edge eST = new Edge("eST", "S", "T", "ST",
            List.of(new Point(0, 0), new Point(100, 0)),
            100, 2, 70, new LatencySpec.Constant(0.5), EdgeState.OPEN);
        return new RoadGraph("test", "test", "attr",
            List.of(S, T), List.of(eST),
            List.of(new OdPair("S", "T", 1.0)),
            4000.0, 4.0, new Bounds(0, 0, 100, 100));
    }

    @Test
    void sameSeedProducesSameMetrics() {
        RoadGraph graph = buildGraph();

        SimulationEngineImpl engine1 = new SimulationEngineImpl(
            graph, RunMode.REFERENCE, SignalMode.FIXED_TIME);
        engine1.start();
        engine1.runTicks(200);
        Metrics m1 = engine1.latest().metrics();

        SimulationEngineImpl engine2 = new SimulationEngineImpl(
            graph, RunMode.REFERENCE, SignalMode.FIXED_TIME);
        engine2.start();
        engine2.runTicks(200);
        Metrics m2 = engine2.latest().metrics();

        assertEquals(m1.measuredCommuteMin(), m2.measuredCommuteMin(), 1e-9,
            "REFERENCE mode should be deterministic");
        assertEquals(m1.activeCars(), m2.activeCars());
        assertEquals(m1.abortsTotal(), m2.abortsTotal());
    }
}
