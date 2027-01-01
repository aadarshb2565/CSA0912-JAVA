package com.flowcity.graph;

import com.flowcity.contract.Edge;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;

/**
 * Reachability queries over the usable edge graph.
 *
 * <p>All operations are read-only on the routing context.
 */
public final class Reachability {

    private Reachability() {}

    /**
     * Returns true if {@code toNodeId} is reachable from {@code fromNodeId}
     * via usable (OPEN, non-banned) edges.
     */
    public static boolean isReachable(RoutingContext ctx, String fromNodeId, String toNodeId) {
        if (!ctx.nodeIds().contains(fromNodeId) || !ctx.nodeIds().contains(toNodeId)) {
            return false;
        }
        if (fromNodeId.equals(toNodeId)) {
            return true;
        }

        Set<String> visited = new HashSet<>();
        Queue<String> queue = new ArrayDeque<>();
        visited.add(fromNodeId);
        queue.add(fromNodeId);

        while (!queue.isEmpty()) {
            String current = queue.poll();
            for (Edge e : ctx.outgoing(current)) {
                String next = e.to();
                if (next.equals(toNodeId)) {
                    return true;
                }
                if (visited.add(next)) {
                    queue.add(next);
                }
            }
        }

        return false;
    }
}
