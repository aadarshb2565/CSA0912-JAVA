package com.flowcity.sim;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.Edge;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.Node;
import com.flowcity.contract.OdPair;
import com.flowcity.contract.Point;
import com.flowcity.contract.RoadGraph;
import com.flowcity.contract.Bounds;
import com.flowcity.contract.RunMode;
import com.flowcity.contract.SignalMode;
import com.flowcity.contract.WorldSnapshot;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies that snapshot collections are immutable (defensive copies).
 */
class SnapshotImmutabilityTest {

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
    void snapshotListsAreImmutable() {
        RoadGraph graph = buildSimpleGraph();
        SimulationEngineImpl engine = new SimulationEngineImpl(
            graph, RunMode.REFERENCE, SignalMode.FIXED_TIME);
        engine.start();
        engine.runTicks(50);

        WorldSnapshot snap = engine.latest();
        assertTrue(snap.edges() != null);

        assertThrows(UnsupportedOperationException.class, () -> snap.edges().add(null));
        assertThrows(UnsupportedOperationException.class, () -> snap.edges().clear());
        assertThrows(UnsupportedOperationException.class, () -> snap.cars().add(null));
        assertThrows(UnsupportedOperationException.class, () -> snap.cars().clear());
        assertThrows(UnsupportedOperationException.class, () -> snap.signals().add(null));
        assertThrows(UnsupportedOperationException.class, () -> snap.signals().clear());
        assertThrows(UnsupportedOperationException.class, () -> snap.parking().add(null));
        assertThrows(UnsupportedOperationException.class, () -> snap.parking().clear());
    }
}
