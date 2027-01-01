package com.flowcity.osm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.Edge;
import com.flowcity.contract.Node;
import com.flowcity.contract.RoadGraph;

import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/**
 * Parses the bundled {@code riverside.json} fixture and asserts the expected
 * graph size and that degree-2 collapse produces edges with multi-point
 * polylines.
 */
class FixtureParseTest {

    private static final Path FIXTURE = Paths.get(
        "src/main/resources/maps/riverside.json");

    @Test
    void fixtureParsesToExpectedGraph() throws Exception {
        OsmParser parser = new OsmParser();
        RoadGraph graph = parser.parse(FIXTURE);

        assertEquals(12, graph.nodes().size(),
            "Expected 12 graph nodes (endpoints after degree-2 collapse)");
        assertEquals(20, graph.edges().size(),
            "Expected 20 directed edges (10 segments x 2 directions)");
        assertEquals("© OpenStreetMap contributors", graph.attribution());

        boolean hasMultiPointPolyline = graph.edges().stream()
            .map(Edge::polyline)
            .anyMatch(p -> p.size() > 2);
        assertTrue(hasMultiPointPolyline,
            "At least one edge should have a polyline with > 2 points " +
            "(proving degree-2 collapse keeps geometry)");
    }

    @Test
    void fixtureHasExpectedTerminalNodes() throws Exception {
        OsmParser parser = new OsmParser();
        RoadGraph graph = parser.parse(FIXTURE);

        java.util.Set<String> nodeIds = graph.nodes().stream()
            .map(Node::id)
            .collect(java.util.stream.Collectors.toSet());

        // S, W, N, E terminals are graph nodes
        assertTrue(nodeIds.contains("1"), "S terminal node present");
        assertTrue(nodeIds.contains("2"), "N terminal node present");
        assertTrue(nodeIds.contains("3"), "W terminal node present");
        assertTrue(nodeIds.contains("4"), "E terminal node present");

        // All nodes have default parking capacity
        for (Node n : graph.nodes()) {
            assertEquals(40, n.parkingCapacity());
        }
    }
}
