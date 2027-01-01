package com.flowcity.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flowcity.contract.RoadGraph;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Logit probabilities sum to 1.0.
 */
class LogitProbabilitySumTest {

    @Test
    void probabilitiesSumToOne() {
        List<List<String>> routes = List.of(
            List.of("e1"),
            List.of("e2"),
            List.of("e3")
        );
        List<Double> pathSizeTerms = List.of(1.0, 1.0, 1.0);
        List<Double> emaCosts = List.of(10.0, 10.0, 10.0);
        double theta = 4.0;

        List<Double> probs = PathSizeLogit.probabilities(routes, pathSizeTerms, emaCosts, theta);

        double sum = 0.0;
        for (double p : probs) {
            sum += p;
        }
        assertEquals(1.0, sum, 1e-9);
    }
}
