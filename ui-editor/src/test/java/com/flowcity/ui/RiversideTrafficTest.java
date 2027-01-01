package com.flowcity.ui;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.Metrics;
import com.flowcity.contract.OdPair;
import com.flowcity.contract.RunMode;
import com.flowcity.contract.SignalMode;
import com.flowcity.contract.WorldSnapshot;
import com.flowcity.osm.OsmParser;
import com.flowcity.sim.SimulationEngineImpl;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies that the bundled riverside.json OSM fixture produces a drivable
 * graph with non-empty OD pairs and that the simulator actually spawns and
 * moves cars over 900 ticks.
 */
class RiversideTrafficTest {

    @Test
    void riversideHasRoutesAndCars(@TempDir Path tmpDir) throws Exception {
        InputStream is = getClass().getResourceAsStream("/maps/riverside.json");
        assertNotNull(is, "Classpath resource /maps/riverside.json must exist");

        Path tmpFile = tmpDir.resolve("riverside.json");
        try (is) {
            Files.copy(is, tmpFile, StandardCopyOption.REPLACE_EXISTING);
        }

        OsmParser parser = new OsmParser();
        com.flowcity.contract.RoadGraph graph = parser.parse(tmpFile);

        List<OdPair> odPairs = graph.odPairs();
        assertNotNull(odPairs, "odPairs must not be null");
        assertTrue(!odPairs.isEmpty(), "odPairs must not be empty");

        Set<String> nodeIds = new java.util.HashSet<>();
        for (com.flowcity.contract.Node n : graph.nodes()) nodeIds.add(n.id());
        for (OdPair od : odPairs) {
            assertTrue(nodeIds.contains(od.origin()), "OD origin " + od.origin() + " not in node set");
            assertTrue(nodeIds.contains(od.dest()), "OD dest " + od.dest() + " not in node set");
            assertTrue(!od.origin().equals(od.dest()), "OD origin == dest " + od.origin());
        }

        System.out.println("Riverside: nodes=" + graph.nodes().size() + " edges=" + graph.edges().size() + " odPairs=" + odPairs.size());

        // Run microsim
        SimulationEngineImpl engine = new SimulationEngineImpl(graph, RunMode.REFERENCE, SignalMode.FIXED_TIME, 42L);
        engine.start();
        engine.runTicks(900);
        WorldSnapshot snap = engine.latest();
        Metrics m = snap.metrics();
        System.out.println("Riverside after 900 ticks: activeCars=" + m.activeCars() + " commute=" + m.measuredCommuteMin());
        assertTrue(m.activeCars() > 0, "Expected active cars > 0 after 900 ticks on riverside, got " + m.activeCars());
        engine.stop();
    }
}
