package com.flowcity.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.Edge;
import com.flowcity.contract.RoadGraph;
import com.flowcity.osm.OsmParser;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end test: loads the bundled {@code maps/riverside.json} OSM fixture
 * from the classpath and parses it through {@link OsmParser}.
 *
 * <p>Verifies that the fixture is a valid OSM Overpass document and that the
 * parser produces a usable {@link RoadGraph} (nodes, edges, bounds, attribution).
 */
class BundledFixtureEndToEndTest {

    @Test
    void loadsBundledRiversideFixture(@TempDir Path tmpDir) throws Exception {
        // Load the fixture from the classpath (not the working directory).
        InputStream is = getClass().getResourceAsStream("/maps/riverside.json");
        assertNotNull(is, "Classpath resource /maps/riverside.json must exist");

        Path tmpFile = tmpDir.resolve("riverside.json");
        try (is) {
            Files.copy(is, tmpFile, StandardCopyOption.REPLACE_EXISTING);
        }

        OsmParser parser = new OsmParser();
        RoadGraph graph = parser.parse(tmpFile);

        assertNotNull(graph, "OsmParser must return a non-null RoadGraph");
        assertEquals("riverside", graph.mapId());
        assertTrue(graph.attribution().contains("OpenStreetMap"),
            "Attribution should contain OpenStreetMap, was: " + graph.attribution());

        // Node count > 0
        assertTrue(graph.nodes().size() > 0, "Graph should contain nodes, got " + graph.nodes().size());

        // Edge count > 0
        assertTrue(graph.edges().size() > 0, "Graph should contain edges, got " + graph.edges().size());

        // worldBounds has non-zero area
        double width = graph.worldBounds().maxX() - graph.worldBounds().minX();
        double height = graph.worldBounds().maxY() - graph.worldBounds().minY();
        assertTrue(width > 0.0, "worldBounds width should be > 0, got " + width);
        assertTrue(height > 0.0, "worldBounds height should be > 0, got " + height);

        // At least one edge has lengthM > 10 (not degenerate)
        boolean anyLongEdge = graph.edges().stream()
            .mapToDouble(Edge::lengthM)
            .anyMatch(len -> len > 10.0);
        assertTrue(anyLongEdge, "At least one edge should have lengthM > 10");
    }
}
