package com.flowcity.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flowcity.contract.Edge;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.Node;
import com.flowcity.contract.OdPair;
import com.flowcity.contract.Point;
import com.flowcity.contract.RoadGraph;
import com.flowcity.contract.Bounds;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Betweenness of edge A→B is 0 on a diamond graph where no shortest path uses it.
 */
class BetweennessTest {

    private RoadGraph buildGraph() {
        Node S = new Node("S", 0, 0, "S", 0, false);
        Node A = new Node("A", 1000, 0, "A", 0, false);
        Node B = new Node("B", 1000, 1000, "B", 0, false);
        Node T = new Node("T", 2000, 0, "T", 0, false);

        Edge eSA = new Edge("eSA", "S", "A", "SA", List.of(new Point(0, 0), new Point(1000, 0)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge eAT = new Edge("eAT", "A", "T", "AT", List.of(new Point(1000, 0), new Point(2000, 0)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge eSB = new Edge("eSB", "S", "B", "SB", List.of(new Point(0, 0), new Point(1000, 1000)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge eBT = new Edge("eBT", "B", "T", "BT", List.of(new Point(1000, 1000), new Point(2000, 0)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge eAB = new Edge("eAB", "A", "B", "AB", List.of(new Point(1000, 0), new Point(1000, 1000)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);

        return new RoadGraph("test", "test", "attr",
            List.of(S, A, B, T),
            List.of(eSA, eAT, eSB, eBT, eAB),
            List.of(new OdPair("S", "T", 1.0)),
            4000.0, 4.0, new Bounds(0, 0, 2000, 1000));
    }

    @Test
    void edgeNotOnShortestPathHasZeroBetweenness() {
        RoadGraph graph = buildGraph();
        RoutingContext ctx = new RoutingContext(graph);
        Map<String, Double> betweenness = Betweenness.compute(ctx);

        assertEquals(0.0, betweenness.get("eAB"), 1e-9);
    }
}
