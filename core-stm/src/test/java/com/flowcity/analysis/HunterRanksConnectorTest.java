package com.flowcity.analysis;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.RoadGraph;
import com.flowcity.headless.RoadGraphLoader;

import org.junit.jupiter.api.Test;

/**
 * ParadoxHunter test: verifies VW connector ranks highly.
 */
class HunterRanksConnectorTest {

    @Test
    void huntRanksVWHighly() {
        RoadGraph graph = new RoadGraphLoader().load("braess");
        ParadoxHunter.ProgressCallback callback = (current, total) -> {
            // No-op
        };

        var results = ParadoxHunter.hunt(graph, 4000.0, 5, callback);

        assertNotNull(results);
        assertTrue(!results.isEmpty(), "Hunter should return results");

        // Check that VW (the midspan connector) appears in the results
        boolean foundVW = results.stream()
            .anyMatch(r -> r.edgeId().equals("VW"));
        assertTrue(foundVW, "VW connector should appear in hunter results");

        // Check that at least one result has a positive delta (harmful edge)
        boolean hasPositiveDelta = results.stream()
            .anyMatch(r -> !r.isSevered() && r.deltaMin() > 0.15);
        assertTrue(hasPositiveDelta,
            "Should find at least one edge with deltaMin > 0.15 min");
    }
}
