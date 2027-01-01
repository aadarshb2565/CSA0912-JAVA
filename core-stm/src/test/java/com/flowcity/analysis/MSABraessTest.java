package com.flowcity.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.RoadGraph;
import com.flowcity.headless.RoadGraphLoader;

import org.junit.jupiter.api.Test;

/**
 * MSA assignment tests on the Braess network.
 *
 * <p>With Linear(150) on SV and WT (tuned for IDM throughput limits):
 * - WITH connector: MSA finds UE ≈ 35.5 min (traffic splits across 3 routes)
 * - WITHOUT connector (VW banned): MSA finds UE ≈ 31.3 min (2000 veh/h on each of 2 routes)
 * 
 * This exhibits the Braess paradox: WITH connector is WORSE than WITHOUT.
 */
class MSABraessTest {

    private RoadGraph loadBraess() {
        return new RoadGraphLoader().load("braess");
    }

    @Test
    void assignWithConnectorReturnsExpectedCost() {
        RoadGraph graph = loadBraess();
        Double cost = MSAAssignment.assign(graph, 4000.0, null);
        assertNotNull(cost, "MSA with connector should return a cost");
        // MSA finds user equilibrium ≈ 35.5 min (not all-or-nothing on connector)
        assertTrue(cost >= 33.0 && cost <= 38.0,
            "Expected WITH connector ~35.5 min, got " + cost);
    }

    @Test
    void assignWithoutConnectorReturnsExpectedCost() {
        RoadGraph graph = loadBraess();
        Double cost = MSAAssignment.assign(graph, 4000.0, "VW");
        assertNotNull(cost, "MSA without connector should return a cost");
        // 2000 veh/h on each of S→V→T and S→W→T: 2000/150 + 18 = 31.33 min
        assertTrue(cost >= 29.0 && cost <= 34.0,
            "Expected WITHOUT connector ~31.3 min, got " + cost);
    }

    @Test
    void braessParadoxWithConnectorWorse() {
        RoadGraph graph = loadBraess();
        Double withConnector = MSAAssignment.assign(graph, 4000.0, null);
        Double withoutConnector = MSAAssignment.assign(graph, 4000.0, "VW");
        assertNotNull(withConnector);
        assertNotNull(withoutConnector);
        // Braess paradox: with connector should be worse (higher cost)
        assertTrue(withConnector > withoutConnector,
            "Braess paradox: WITH connector (" + withConnector + " min) should be " +
            "worse than WITHOUT (" + withoutConnector + " min)");
    }
}
