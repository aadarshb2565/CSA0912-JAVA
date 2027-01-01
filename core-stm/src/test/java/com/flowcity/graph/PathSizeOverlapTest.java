package com.flowcity.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.Edge;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.Node;
import com.flowcity.contract.Point;
import com.flowcity.contract.RoadGraph;
import com.flowcity.contract.Bounds;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Two routes sharing 3 of 4 edges have path size < 1.0 for both.
 */
class PathSizeOverlapTest {

    private RoadGraph buildGraph() {
        Node n0 = new Node("n0", 0, 0, "n0", 0, false);
        Node n1 = new Node("n1", 1000, 0, "n1", 0, false);
        Node n2 = new Node("n2", 2000, 0, "n2", 0, false);
        Node n3 = new Node("n3", 3000, 0, "n3", 0, false);
        Node n4 = new Node("n4", 3000, 1000, "n4", 0, false);

        Edge e1 = new Edge("e1", "n0", "n1", "e1", List.of(new Point(0, 0), new Point(1000, 0)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge e2 = new Edge("e2", "n1", "n2", "e2", List.of(new Point(1000, 0), new Point(2000, 0)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge e3 = new Edge("e3", "n2", "n3", "e3", List.of(new Point(2000, 0), new Point(3000, 0)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge e4 = new Edge("e4", "n3", "n4", "e4", List.of(new Point(3000, 0), new Point(3000, 1000)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);
        Edge e5 = new Edge("e5", "n2", "n4", "e5", List.of(new Point(2000, 0), new Point(3000, 1000)),
            1000, 2, 70, new LatencySpec.Constant(1.0), EdgeState.OPEN);

        return new RoadGraph("test", "test", "attr",
            List.of(n0, n1, n2, n3, n4),
            List.of(e1, e2, e3, e4, e5),
            List.of(),
            4000.0, 4.0, new Bounds(0, 0, 3000, 1000));
    }

    @Test
    void sharedEdgesReducePathSizeBelowOne() {
        RoadGraph graph = buildGraph();
        RoutingContext ctx = new RoutingContext(graph);

        List<List<String>> routes = List.of(
            List.of("e1", "e2", "e3", "e4"),
            List.of("e1", "e2", "e3", "e5")
        );

        List<Double> pathSizes = PathSizeLogit.computePathSize(ctx, routes);

        assertEquals(2, pathSizes.size());
        for (double ps : pathSizes) {
            assertTrue(ps < 1.0, "Path size should be < 1.0 for overlapping routes, got " + ps);
        }
    }
}
