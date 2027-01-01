package com.flowcity.analysis;

import com.flowcity.contract.RoadGraph;

import java.util.ArrayList;
import java.util.List;

/**
 * Demand sweep analysis: computes MSA curves with and without a candidate
 * edge across a range of demand levels, and identifies the Braess paradox
 * window.
 *
 * <p>All methods are purely functional: they do not mutate the input
 * {@link RoadGraph}.
 */
public final class DemandSweep {

    private static final double DEMAND_MIN = 400.0;
    private static final double DEMAND_MAX = 8000.0;
    private static final double DEMAND_STEP = 316.0;
    private static final double PARADOX_THRESHOLD = 0.05; // minutes

    private DemandSweep() {}

    /** A single point on the sweep curve. */
    public record SweepPoint(
        double demand,
        double withEdge,
        double withoutEdge,
        double optimum
    ) {}

    /** Result of a demand sweep. */
    public record SweepResult(
        List<SweepPoint> points,
        Double paradoxWindowLow,
        Double paradoxWindowHigh
    ) {}

    /**
     * Sweeps demand from 400 to 8000 veh/h in steps of 316, computing MSA
     * with and without the candidate edge at each demand level.
     *
     * @param graph           the immutable road graph
     * @param candidateEdgeId edge id to test removing (may be null)
     * @return sweep results including paradox window bounds
     */
    public static SweepResult sweep(RoadGraph graph, String candidateEdgeId) {
        List<SweepPoint> points = new ArrayList<>();
        Double paradoxWindowLow = null;
        Double paradoxWindowHigh = null;

        for (double demand = DEMAND_MIN; demand <= DEMAND_MAX + 1e-9; demand += DEMAND_STEP) {
            Double withEdge = MSAAssignment.assign(graph, demand, null);
            Double withoutEdge = MSAAssignment.assign(graph, demand, candidateEdgeId);

            Double optimum = null;
            if (withEdge != null && withoutEdge != null) {
                optimum = Math.min(withEdge, withoutEdge);
            } else if (withEdge != null) {
                optimum = withEdge;
            } else if (withoutEdge != null) {
                optimum = withoutEdge;
            }

            points.add(new SweepPoint(
                demand,
                withEdge != null ? withEdge : Double.NaN,
                withoutEdge != null ? withoutEdge : Double.NaN,
                optimum != null ? optimum : Double.NaN
            ));

            // Paradox: removing the edge improves commute time by > 0.05 min
            if (withEdge != null && withoutEdge != null
                && withoutEdge < withEdge - PARADOX_THRESHOLD) {
                if (paradoxWindowLow == null) {
                    paradoxWindowLow = demand;
                }
                paradoxWindowHigh = demand;
            }
        }

        return new SweepResult(List.copyOf(points), paradoxWindowLow, paradoxWindowHigh);
    }
}
