package com.flowcity.graph;

import com.flowcity.contract.Edge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Computes edge betweenness centrality using Brandes' algorithm on the OPEN
 * graph.
 *
 * <p>For each source node, a BFS shortest-path DAG is built, and dependencies
 * are accumulated backwards. Edge betweenness counts the fraction of shortest
 * paths between all node pairs that pass through each edge.
 *
 * <p>All operations are read-only on the routing context.
 */
public final class Betweenness {

    private Betweenness() {}

    /**
     * Computes edge betweenness for all usable edges.
     *
     * @param ctx the routing context (immutable)
     * @return map of edge id to betweenness score
     */
    public static Map<String, Double> compute(RoutingContext ctx) {
        Map<String, Double> betweenness = new HashMap<>();
        for (String id : ctx.usableEdgeIds()) {
            betweenness.put(id, 0.0);
        }

        List<String> nodes = new ArrayList<>(ctx.nodeIds());

        for (String source : nodes) {
            // BFS from source (unweighted shortest paths by hop count)
            Map<String, Integer> dist = new HashMap<>();
            Map<String, Double> sigma = new HashMap<>();
            Map<String, List<String>> predecessors = new HashMap<>();
            List<String> order = new ArrayList<>();

            dist.put(source, 0);
            sigma.put(source, 1.0);

            List<String> queue = new ArrayList<>();
            queue.add(source);

            while (!queue.isEmpty()) {
                String v = queue.remove(0);
                order.add(v);
                for (Edge e : ctx.outgoing(v)) {
                    String w = e.to();
                    if (!dist.containsKey(w)) {
                        dist.put(w, dist.get(v) + 1);
                        queue.add(w);
                    }
                    if (dist.get(w) == dist.get(v) + 1) {
                        sigma.merge(w, sigma.get(v), Double::sum);
                        predecessors.computeIfAbsent(w, k -> new ArrayList<>()).add(v);
                    }
                }
            }

            // Accumulate dependencies in reverse order of distance
            Map<String, Double> delta = new HashMap<>();
            for (int i = order.size() - 1; i >= 0; i--) {
                String w = order.get(i);
                List<String> preds = predecessors.getOrDefault(w, List.of());
                for (String v : preds) {
                    // Find the edge from v to w
                    Edge edge = findEdge(ctx, v, w);
                    if (edge != null) {
                        double contribution = (sigma.get(v) / sigma.get(w)) * (1.0 + delta.getOrDefault(w, 0.0));
                        betweenness.merge(edge.id(), contribution, Double::sum);
                        delta.merge(v, contribution, Double::sum);
                    }
                }
            }
        }

        // Remove direct-edge contributions: each edge gets 1.0 from the
        // trivial path where the edge IS the entire source→target path.
        // Betweenness measures transit through an edge, not the edge itself.
        for (String id : ctx.usableEdgeIds()) {
            betweenness.merge(id, -1.0, Double::sum);
        }

        return betweenness;
    }

    private static Edge findEdge(RoutingContext ctx, String from, String to) {
        for (Edge e : ctx.outgoing(from)) {
            if (e.to().equals(to)) {
                return e;
            }
        }
        return null;
    }
}
