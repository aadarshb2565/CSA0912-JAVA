package com.flowcity.graph;

import com.flowcity.contract.Edge;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

/**
 * Finds the nearest node with free parking capacity via BFS.
 *
 * <p>All operations are read-only on the routing context.
 */
public final class NearestParking {

    private NearestParking() {}

    /**
     * BFS from {@code fromNodeId}, returning the first node with free capacity
     * (capacity &gt; 0 in {@code parkingCapacities}). Returns {@code null} if
     * no such node is reachable.
     */
    public static String findNearest(RoutingContext ctx, String fromNodeId,
                                     Map<String, Integer> parkingCapacities) {
        if (!ctx.nodeIds().contains(fromNodeId)) {
            return null;
        }

        Set<String> visited = new HashSet<>();
        Queue<String> queue = new ArrayDeque<>();
        visited.add(fromNodeId);
        queue.add(fromNodeId);

        while (!queue.isEmpty()) {
            String current = queue.poll();
            Integer cap = parkingCapacities.get(current);
            if (cap != null && cap > 0) {
                return current;
            }
            for (Edge e : ctx.outgoing(current)) {
                String next = e.to();
                if (visited.add(next)) {
                    queue.add(next);
                }
            }
        }

        return null;
    }
}
