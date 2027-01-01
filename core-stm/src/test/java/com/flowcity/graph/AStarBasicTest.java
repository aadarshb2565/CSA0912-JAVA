package com.flowcity.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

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
 * A* finds the lower-latency path on a simple 4-node graph.
 */
class AStarBasicTest {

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
    void findsLowerLatencyPath() {
        RoadGraph graph = buildGraph();
        RoutingContext ctx = new RoutingContext(graph);
        List<String> path = AStar.findPath(ctx, "S", "T", Map.of());

        assertNotNull(path);
        assertEquals(2, path.size());
        assertEquals("eSV", path.get(0));
        assertEquals("eVT", path.get(1));
    }
}
