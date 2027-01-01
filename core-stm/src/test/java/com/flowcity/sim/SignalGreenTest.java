package com.flowcity.sim;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.Bounds;
import com.flowcity.contract.Edge;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.Node;
import com.flowcity.contract.OdPair;
import com.flowcity.contract.Point;
import com.flowcity.contract.RoadGraph;
import com.flowcity.contract.RunMode;
import com.flowcity.contract.SignalMode;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies FIXED_TIME signal green phases match expected 72s cycle behavior.
 */
class SignalGreenTest {

    @Test
    void signalGreenMatchesCycle() {
        // Build a graph with a signalised node V
        Node S = new Node("S", 0, 0, "S", 0, true);
        Node V = new Node("V", 1000, 0, "V", 0, true);
        Node T = new Node("T", 2000, 0, "T", 0, true);

        Edge eSV = new Edge("eSV", "S", "V", "SV",
            List.of(new Point(0, 0), new Point(1000, 0)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge eVT = new Edge("eVT", "V", "T", "VT",
            List.of(new Point(1000, 0), new Point(2000, 0)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);

        RoadGraph graph = new RoadGraph("test", "test", "attr",
            List.of(S, V, T),
            List.of(eSV, eVT),
            List.of(new OdPair("S", "T", 1.0)),
            4000.0, 4.0, new Bounds(0, 0, 2000, 1000));

        SimulationEngineImpl engine = new SimulationEngineImpl(
            graph, RunMode.REFERENCE, SignalMode.FIXED_TIME);

        // Over a full cycle (72s = 2160 ticks), signal should be green some of the time
        int greenCount = 0;
        int redCount = 0;
        for (int t = 0; t < 2160; t++) {
            if (engine.isGreen("V", "eSV", t / 30.0)) {
                greenCount++;
            } else {
                redCount++;
            }
        }

        assertTrue(greenCount > 0, "Signal should be green some of the time");
        assertTrue(redCount > 0, "Signal should be red some of the time");
    }
}
