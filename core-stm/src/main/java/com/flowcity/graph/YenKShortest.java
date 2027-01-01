package com.flowcity.graph;

import com.flowcity.contract.Edge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Yen's k-shortest paths algorithm for k &le; 4 alternative routes.
 *
 * <p>Finds up to k loopless paths from origin to destination, ordered by cost.
 * Each candidate path is checked for duplicates before being added to the
 * result. Returns an empty list if no path exists.
 *
 * <p>All operations are read-only on the routing context.
 */
public final class YenKShortest {

    private YenKShortest() {}

    /**
     * Finds up to k alternative paths from origin to destination.
     *
     * @param ctx    the routing context (immutable)
     * @param origin the origin node id
     * @param dest   the destination node id
     * @param k      maximum number of paths (capped at 4)
     * @param costFn cost function mapping a list of edge ids to total cost
     * @return list of paths (each a list of edge ids), ordered by cost
     */
    public static List<List<String>> findKPaths(RoutingContext ctx, String origin, String dest,
                                                 int k, AStar.CostFn costFn) {
        if (k <= 0 || !ctx.nodeIds().contains(origin) || !ctx.nodeIds().contains(dest)) {
            return List.of();
        }
        k = Math.min(k, 4);

        List<List<String>> A = new ArrayList<>(); // final k paths
        Map<List<String>, Double> candidateCosts = new HashMap<>();

        // First path: shortest path with no banned edges
        List<String> P0 = AStar.findPath(ctx, origin, dest, Map.of());
        if (P0 == null || P0.isEmpty()) {
            return List.of();
        }
        A.add(List.copyOf(P0));

        for (int kk = 1; kk < k; kk++) {
            List<String> prev = A.get(kk - 1);
            int n = prev.size();

            for (int s = 0; s < n; s++) {
                // Spur node: origin if s==0, else the "to" node of edge at index s-1
                String spurNode;
                if (s == 0) {
                    spurNode = origin;
                } else {
                    Edge e = ctx.edgeById(prev.get(s - 1));
                    spurNode = e.to();
                }

                // Root path edges: first s edges of prev
                List<String> rootEdges = prev.subList(0, s);

                // Collect banned edges: edges used by previous paths with same root
                Set<String> bannedEdges = new HashSet<>();
                for (List<String> p : A) {
                    if (p.size() > s && prefixMatches(p, rootEdges)) {
                        bannedEdges.add(p.get(s));
                    }
                }

                // Build filtered context with banned edges
                RoutingContext spurCtx = new RoutingContext(ctx.graph(), bannedEdges);

                List<String> spurPath = AStar.findPath(spurCtx, spurNode, dest, Map.of());
                if (spurPath == null || spurPath.isEmpty()) {
                    continue;
                }

                // Total path = rootEdges + spurPath
                List<String> totalPath = new ArrayList<>(rootEdges);
                totalPath.addAll(spurPath);

                if (!A.contains(totalPath) && !candidateCosts.containsKey(totalPath)) {
                    candidateCosts.put(List.copyOf(totalPath), costFn.apply(totalPath));
                }
            }

            if (candidateCosts.isEmpty()) {
                break;
            }

            // Pick lowest cost candidate
            List<String> best = candidateCosts.entrySet().stream()
                .min(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);
            if (best == null) {
                break;
            }
            A.add(List.copyOf(best));
            candidateCosts.remove(best);
        }

        return A;
    }

    private static boolean prefixMatches(List<String> path, List<String> prefix) {
        if (prefix.size() > path.size()) {
            return false;
        }
        for (int i = 0; i < prefix.size(); i++) {
            if (!path.get(i).equals(prefix.get(i))) {
                return false;
            }
        }
        return true;
    }
}
