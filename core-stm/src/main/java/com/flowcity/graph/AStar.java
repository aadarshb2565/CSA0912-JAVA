package com.flowcity.graph;

import com.flowcity.contract.Edge;
import com.flowcity.contract.LatencySpec;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * A* pathfinder over the immutable routing graph.
 *
 * <p>Cost per edge is computed from the edge's {@link LatencySpec} and the
 * current flow estimate (vehicles per hour). The heuristic is the Euclidean
 * distance between node coordinates divided by the maximum network speed
 * (kph/3.6 converted to minutes).
 *
 * <p>Returns {@code null} if no path exists. All operations are read-only on
 * the routing context.
 */
public final class AStar {

    private AStar() {}

    /**
     * Finds the minimum-cost path from origin to destination.
     *
     * @param ctx    the routing context (immutable)
     * @param origin the origin node id
     * @param dest   the destination node id
     * @param flow   map of edge id to current flow in veh/h (edges not present
     *               are treated as zero flow)
     * @return list of edge ids forming the path, or {@code null} if no path
     */
    public static List<String> findPath(RoutingContext ctx, String origin, String dest,
                                        Map<String, Double> flow) {
        if (!ctx.nodeIds().contains(origin) || !ctx.nodeIds().contains(dest)) {
            return null;
        }
        if (origin.equals(dest)) {
            return List.of();
        }

        double maxSpeedMps = maxSpeedMps(ctx);

        Map<String, Double> gScore = new HashMap<>();
        gScore.put(origin, 0.0);

        Map<String, String[]> cameFrom = new HashMap<>();

        Map<String, Double> fScore = new HashMap<>();
        fScore.put(origin, heuristic(ctx, origin, dest, maxSpeedMps));

        PriorityQueue<String> open = new PriorityQueue<>(
            Comparator.comparingDouble(fScore::get));
        open.add(origin);

        Set<String> closed = new HashSet<>();

        while (!open.isEmpty()) {
            String current = open.poll();
            if (current.equals(dest)) {
                return reconstructPath(cameFrom, current);
            }
            if (!closed.add(current)) {
                continue;
            }

            for (Edge e : ctx.outgoing(current)) {
                if (closed.contains(e.to())) {
                    continue;
                }
                double edgeCost = edgeLatency(e, flow.getOrDefault(e.id(), 0.0));
                double tentativeG = gScore.getOrDefault(current, Double.MAX_VALUE) + edgeCost;
                if (tentativeG < gScore.getOrDefault(e.to(), Double.MAX_VALUE)) {
                    cameFrom.put(e.to(), new String[]{e.id(), current});
                    gScore.put(e.to(), tentativeG);
                    fScore.put(e.to(), tentativeG + heuristic(ctx, e.to(), dest, maxSpeedMps));
                    open.add(e.to());
                }
            }
        }

        return null;
    }

    private static double maxSpeedMps(RoutingContext ctx) {
        double maxKph = 0.0;
        for (Edge e : ctx.graph().edges()) {
            if (e.kph() > maxKph) {
                maxKph = e.kph();
            }
        }
        return maxKph > 0 ? maxKph / 3.6 : 16.67; // ~60 kph fallback
    }

    private static double heuristic(RoutingContext ctx, String nodeId, String dest,
                                    double maxSpeedMps) {
        Double x1 = ctx.nodeX(nodeId);
        Double y1 = ctx.nodeY(nodeId);
        Double x2 = ctx.nodeX(dest);
        Double y2 = ctx.nodeY(dest);
        if (x1 == null || y1 == null || x2 == null || y2 == null) {
            return 0.0;
        }
        double dx = x2 - x1;
        double dy = y2 - y1;
        double distanceM = Math.sqrt(dx * dx + dy * dy);
        // seconds -> minutes
        return distanceM / maxSpeedMps / 60.0;
    }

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

    private static List<String> reconstructPath(Map<String, String[]> cameFrom, String current) {
        List<String> edgeIds = new ArrayList<>();
        while (cameFrom.containsKey(current)) {
            String[] entry = cameFrom.get(current);
            edgeIds.add(0, entry[0]);
            current = entry[1];
        }
        return edgeIds;
    }

    /** Cost function type: takes a list of edge ids, returns total cost in minutes. */
    @FunctionalInterface
    public interface CostFn {
        double apply(List<String> edgeIds);
    }
}
