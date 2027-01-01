package com.flowcity.analysis;

import com.flowcity.contract.Edge;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.OdPair;
import com.flowcity.contract.RoadGraph;
import com.flowcity.graph.AStar;
import com.flowcity.graph.Reachability;
import com.flowcity.graph.RoutingContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Method of Successive Averages (MSA) static traffic assignment.
 *
 * <p>Implements MSA for 70 iterations with step size 1/k at iteration k.
 * Each iteration performs an all-or-nothing assignment of every OD pair
 * onto its shortest path under current edge flows, then updates flows
 * incrementally.
 *
 * <p>All methods are purely functional: they do not mutate the input
 * {@link RoadGraph}.
 */
public final class MSAAssignment {

    private static final int ITERATIONS = 70;

    private MSAAssignment() {}

    /** Result of an MSA run: average commute time and per-edge flows. */
    public record MsaResult(double avgCommuteMin, Map<String, Double> flows) {}

    /**
     * Runs MSA assignment and returns the network-wide average commute time.
     *
     * @param graph       the immutable road graph
     * @param demandVph   total demand in vehicles per hour
     * @param bannedEdgeId edge id to ban (null for no ban), or null
     * @return average commute time in minutes, or {@code null} if any OD
     *         pair is severed by the banned edge
     */
    public static Double assign(RoadGraph graph, double demandVph, String bannedEdgeId) {
        MsaResult result = compute(graph, demandVph, bannedEdgeId);
        return result == null ? null : result.avgCommuteMin();
    }

    /**
     * Runs MSA assignment and returns per-edge flows.
     *
     * @param graph       the immutable road graph
     * @param demandVph   total demand in vehicles per hour
     * @param bannedEdgeId edge id to ban (null for no ban)
     * @return map of edge id to flow in veh/h, or {@code null} if severed
     */
    public static Map<String, Double> flows(RoadGraph graph, double demandVph,
                                            String bannedEdgeId) {
        MsaResult result = compute(graph, demandVph, bannedEdgeId);
        return result == null ? null : result.flows();
    }

    /** Full MSA computation returning both cost and flows. */
    private static MsaResult compute(RoadGraph graph, double demandVph,
                                     String bannedEdgeId) {
        RoutingContext ctx = new RoutingContext(graph, bannedEdgeId);

        // Check reachability for all OD pairs
        for (OdPair od : graph.odPairs()) {
            if (!Reachability.isReachable(ctx, od.origin(), od.dest())) {
                return null;
            }
        }

        // Initialize flows to zero
        Map<String, Double> flows = new HashMap<>();
        for (Edge e : graph.edges()) {
            flows.put(e.id(), 0.0);
        }

        double totalDemand = graph.odPairs().stream()
            .mapToDouble(od -> od.share() * demandVph).sum();

        // MSA iterations: k = 1..70, step = 1/k
        for (int k = 1; k <= ITERATIONS; k++) {
            double step = 1.0 / k;

            // All-or-nothing assignment per OD pair
            Map<String, Double> assignedFlows = new HashMap<>();
            for (Edge e : graph.edges()) {
                assignedFlows.put(e.id(), 0.0);
            }

            for (OdPair od : graph.odPairs()) {
                double odDemand = od.share() * demandVph;
                List<String> path = AStar.findPath(ctx, od.origin(), od.dest(), flows);
                if (path != null && !path.isEmpty()) {
                    for (String edgeId : path) {
                        assignedFlows.merge(edgeId, odDemand, Double::sum);
                    }
                }
            }

            // Incremental flow update: x = x + (1/k) * (y - x)
            for (Map.Entry<String, Double> entry : flows.entrySet()) {
                String edgeId = entry.getKey();
                double x = entry.getValue();
                double y = assignedFlows.getOrDefault(edgeId, 0.0);
                entry.setValue(x + step * (y - x));
            }
        }

        // Compute network-wide average commute time
        double totalTravelTime = 0.0;
        for (Edge e : graph.edges()) {
            double flow = flows.get(e.id());
            double cost = edgeLatency(e, flow);
            totalTravelTime += flow * cost;
        }

        double avgCommuteMin = totalDemand > 0 ? totalTravelTime / totalDemand : 0.0;
        return new MsaResult(avgCommuteMin, Map.copyOf(flows));
    }

    /** Edge latency in minutes for a given flow (veh/h). */
    private static double edgeLatency(Edge e, double flowVph) {
        LatencySpec spec = e.latency();
        if (spec instanceof LatencySpec.Constant c) {
            return c.t0Min();
        } else if (spec instanceof LatencySpec.Linear l) {
            double freeFlowMin = e.lengthM() / 1000.0 / e.kph() * 60.0;
            return Math.max(flowVph / l.divisor(), Math.max(freeFlowMin, 0.05));
        } else if (spec instanceof LatencySpec.Bpr b) {
            double ratio = flowVph / b.capacityVph();
            return b.t0Min() * (1.0 + 0.15 * Math.pow(ratio, 4.0));
        }
        return 0.0;
    }
}
