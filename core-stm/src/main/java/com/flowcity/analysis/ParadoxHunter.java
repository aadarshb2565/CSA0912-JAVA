package com.flowcity.analysis;

import com.flowcity.contract.Edge;
import com.flowcity.contract.RoadGraph;
import com.flowcity.graph.Betweenness;
import com.flowcity.graph.RoutingContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ParadoxHunter: identifies edges whose removal would worsen network
 * performance (the Braess paradox).
 *
 * <p>Shortlists OPEN edges ranked by betweenness centrality scaled by flow,
 * then runs MSA with each candidate edge banned to compute the impact.
 *
 * <p>All methods are purely functional: they do not mutate the input
 * {@link RoadGraph}.
 */
public final class ParadoxHunter {

    private static final int DEFAULT_TOP_N = 20;

    private ParadoxHunter() {}

    /** Result of hunting a single candidate edge. */
    public record HunterResult(
        String edgeId,
        String edgeName,
        double baselineMin,
        double removedMin,
        double deltaMin,
        double deltaPct,
        boolean isSevered
    ) {}

    /** Progress callback for UI updates during the hunt loop. */
    @FunctionalInterface
    public interface ProgressCallback {
        void onProgress(int current, int total);
    }

    /**
     * Hunts for paradoxical edges: ranks OPEN edges by
     * betweenness * (1 + flow / 500), then runs MSA with each candidate
     * edge banned to compute the commute-time delta.
     *
     * @param graph           the immutable road graph
     * @param currentDemandVph demand level for flow computation
     * @param topN            maximum number of candidates to evaluate
     * @param callback        progress callback (may be null)
     * @return ranked list of HunterResult, sorted by deltaMin descending
     */
    public static List<HunterResult> hunt(RoadGraph graph, double currentDemandVph,
                                          int topN, ProgressCallback callback) {
        RoutingContext ctx = new RoutingContext(graph);

        // Baseline MSA without any banned edge
        Map<String, Double> baselineFlows =
            MSAAssignment.flows(graph, currentDemandVph, null);
        Double baselineMin = MSAAssignment.assign(graph, currentDemandVph, null);

        // Betweenness centrality on the full graph
        Map<String, Double> betweenness = Betweenness.compute(ctx);

        // Rank OPEN edges by betweenness * (1 + flow / 500)
        List<Map.Entry<String, Double>> ranked = new ArrayList<>();
        for (String edgeId : ctx.usableEdgeIds()) {
            Edge edge = ctx.edgeById(edgeId);
            if (edge == null) continue;
            double b = betweenness.getOrDefault(edgeId, 0.0);
            double f = baselineFlows != null ? baselineFlows.getOrDefault(edgeId, 0.0) : 0.0;
            double score = b * (1.0 + f / 500.0);
            ranked.add(Map.entry(edgeId, score));
        }

        ranked.sort((a, b2) -> Double.compare(b2.getValue(), a.getValue()));

        int limit = Math.min(topN, ranked.size());
        List<HunterResult> results = new ArrayList<>();

        for (int i = 0; i < limit; i++) {
            String edgeId = ranked.get(i).getKey();
            Edge edge = ctx.edgeById(edgeId);

            if (callback != null) {
                callback.onProgress(i + 1, limit);
            }

            if (edge == null) continue;

            Double removedMin = MSAAssignment.assign(graph, currentDemandVph, edgeId);
            boolean isSevered = removedMin == null;

            double deltaMin = isSevered ? Double.NaN : baselineMin - removedMin;
            double deltaPct;
            if (isSevered || baselineMin == null || baselineMin == 0.0) {
                deltaPct = Double.NaN;
            } else {
                deltaPct = (deltaMin / baselineMin) * 100.0;
            }

            results.add(new HunterResult(
                edgeId,
                edge.name(),
                baselineMin != null ? baselineMin : Double.NaN,
                isSevered ? Double.NaN : removedMin,
                deltaMin,
                deltaPct,
                isSevered
            ));
        }

        // Sort by deltaMin descending (most harmful first)
        results.sort((a, b2) -> Double.compare(b2.deltaMin(), a.deltaMin()));

        return results;
    }

    /** Hunt with default topN = 20. */
    public static List<HunterResult> hunt(RoadGraph graph, double currentDemandVph,
                                          ProgressCallback callback) {
        return hunt(graph, currentDemandVph, DEFAULT_TOP_N, callback);
    }
}
