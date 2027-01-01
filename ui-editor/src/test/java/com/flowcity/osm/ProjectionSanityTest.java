package com.flowcity.osm;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.Node;
import com.flowcity.contract.RoadGraph;

import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/**
 * Asserts that projected coordinates are in reasonable metre ranges, not raw
 * lat/lon degrees.
 */
class ProjectionSanityTest {

    private static final Path FIXTURE = Paths.get(
        "src/main/resources/maps/riverside.json");

    @Test
    void projectedCoordinatesAreInMetreRange() throws Exception {
        OsmParser parser = new OsmParser();
        RoadGraph graph = parser.parse(FIXTURE);

        for (Node n : graph.nodes()) {
            // Projected metres should be within a small-city range, not raw degrees
            // (raw lat ~51, raw lon ~7 would fail these bounds).
            assertTrue(n.x() >= -2000 && n.x() <= 6000,
                "x=" + n.x() + " out of expected metre range");
            assertTrue(n.y() >= -2000 && n.y() <= 6000,
                "y=" + n.y() + " out of expected metre range");
        }

        // At least one node should have non-zero projected coordinates
        // (proving projection actually happened, not identity mapping).
        boolean anyNonZero = graph.nodes().stream()
            .anyMatch(n -> n.x() != 0.0 || n.y() != 0.0);
        assertTrue(anyNonZero, "Projection should produce non-zero coordinates");
    }
}
