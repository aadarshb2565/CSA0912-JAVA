package com.flowcity.osm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flowcity.contract.Edge;
import com.flowcity.contract.RoadGraph;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Asserts oneway handling: {@code oneway=yes} produces exactly 1 directed Edge,
 * while the default (no oneway tag) produces 2 directed Edges (forward and
 * reverse).
 */
class OnewayTest {

    @TempDir
    Path tempDir;

    @Test
    void onewayYesProducesSingleEdge() throws Exception {
        String json = """
            {
              "elements": [
                {"type": "node", "id": 1, "lat": 51.0, "lon": 7.0},
                {"type": "node", "id": 2, "lat": 51.001, "lon": 7.001},
                {"type": "way", "id": 100, "nodes": [1, 2],
                 "tags": {"highway": "primary", "oneway": "yes"}}
              ]
            }
            """;
        Path file = tempDir.resolve("oneway.json");
        Files.writeString(file, json);

        OsmParser parser = new OsmParser();
        RoadGraph graph = parser.parse(file);

        long oneWayEdges = graph.edges().stream()
            .filter(e -> e.from().equals("1") && e.to().equals("2"))
            .count();
        assertEquals(1, oneWayEdges,
            "oneway=yes way must produce exactly 1 directed edge");
    }

    @Test
    void defaultProducesTwoEdges() throws Exception {
        String json = """
            {
              "elements": [
                {"type": "node", "id": 3, "lat": 51.0, "lon": 7.001},
                {"type": "node", "id": 4, "lat": 51.001, "lon": 7.002},
                {"type": "way", "id": 200, "nodes": [3, 4],
                 "tags": {"highway": "primary"}}
              ]
            }
            """;
        Path file = tempDir.resolve("twoway.json");
        Files.writeString(file, json);

        OsmParser parser = new OsmParser();
        RoadGraph graph = parser.parse(file);

        long forward = graph.edges().stream()
            .filter(e -> e.from().equals("3") && e.to().equals("4"))
            .count();
        long reverse = graph.edges().stream()
            .filter(e -> e.from().equals("4") && e.to().equals("3"))
            .count();
        assertEquals(1, forward, "Default way must produce forward edge");
        assertEquals(1, reverse, "Default way must produce reverse edge");
    }
}
