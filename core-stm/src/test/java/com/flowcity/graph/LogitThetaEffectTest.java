package com.flowcity.graph;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.RoadGraph;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Higher theta concentrates probability on the lowest-cost route.
 */
class LogitThetaEffectTest {

    @Test
    void higherThetaConcentratesOnLowestCost() {
        List<List<String>> routes = List.of(
            List.of("e1"), // low cost
            List.of("e2")  // high cost
        );
        List<Double> pathSizeTerms = List.of(1.0, 1.0);
        List<Double> emaCosts = List.of(5.0, 10.0);

        List<Double> probsLowTheta = PathSizeLogit.probabilities(routes, pathSizeTerms, emaCosts, 0.3);
        List<Double> probsHighTheta = PathSizeLogit.probabilities(routes, pathSizeTerms, emaCosts, 14.0);

        // With higher theta, probability on lowest-cost route (e1) should be higher
        assertTrue(probsHighTheta.get(0) > probsLowTheta.get(0),
            "Higher theta should concentrate on lowest-cost route");
    }
}
