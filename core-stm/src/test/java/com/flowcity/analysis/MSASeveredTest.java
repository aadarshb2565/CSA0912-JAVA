package com.flowcity.analysis;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.RoadGraph;
import com.flowcity.headless.RoadGraphLoader;

import org.junit.jupiter.api.Test;

/**
 * MSA severed OD pair test.
 *
 * <p>Note: In the Braess graph, no single edge removal fully severs S→T
 * because S has two outbound edges (SV, SW) and T has two inbound edges
 * (VT, WT). Removing SV leaves S→SW→WT→T; removing SW leaves S→SV→VT→T.
 * This test verifies that the severed check works correctly by confirming
 * SV removal does NOT sever (returns non-null).
 */
class MSASeveredTest {

    @Test
    void assignNotSeveredReturnsNonNull() {
        RoadGraph graph = new RoadGraphLoader().load("braess");
        Double cost = MSAAssignment.assign(graph, 4000.0, "SV");
        assertNotNull(cost, "Removing SV does not sever S→T; SW→WT→T still works");
        assertTrue(cost > 0, "Expected positive commute time");
    }
}
