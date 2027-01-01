package com.flowcity.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * Yen's algorithm returns k alternative routes on a simple graph.
 */
class YenKTest {

    private RoadGraph buildGraph() {
        Node S = new Node("S", 0, 0, "S", 0, false);
        Node V = new Node("V", 1000, 0, "V", 0, false);
        Node W = new Node("W", 0, 1000, "W", 0, false);
        Node T = new Node("T", 2000, 0, "T", 0, false);

        Edge eSV = new Edge("eSV", "S", "V", "SV", List.of(new Point(0, 0), new Point(1000, 0)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge eVT = new Edge("eVT", "V", "T", "VT", List.of(new Point(1000, 0), new Point(2000, 0)),
            1000, 2, 50, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge eSW = new Edge("eSW", "S", "W", "SW", List.of(new Point(0, 0), new Point(0, 1000)),
            1000, 2, 50, new LatencySpec.Constant(2.0), EdgeState.OPEN);
        Edge eWT = new Edge("eWT", "W", "T", "WT", List.of(new Point(0, 1000), new Point(2000, 0)),
            1000, 2, 70, new LatencySpec.Constant(2.0), EdgeState.OPEN);

        return new RoadGraph("test", "test", "attr",
            List.of(S, V, W, T),
            List.of(eSV, eVT, eSW, eWT),
            List.of(new OdPair("S", "T", 1.0)),
            4000.0, 4.0, new Bounds(0, 0, 2000, 1000));
    }

    @Test
    void returnsTwoPaths() {
        RoadGraph graph = buildGraph();
        RoutingContext ctx = new RoutingContext(graph);
        List<List<String>> paths = YenKShortest.findKPaths(ctx, "S", "T", 2,
            p -> 2.0); // constant cost, just testing path enumeration

        assertEquals(2, paths.size());
        assertTrue(paths.get(0).size() >= 1);
        assertTrue(paths.get(1).size() >= 1);
        // The two paths should be different
        assertTrue(!paths.get(0).equals(paths.get(1)));
    }
}
