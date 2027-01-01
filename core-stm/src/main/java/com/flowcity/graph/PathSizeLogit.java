package com.flowcity.graph;

import com.flowcity.contract.Edge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Path-size logit route choice model.
 *
 * <p>Computes path-size terms that penalize overlapping routes, and converts
 * path costs and sizes into route choice probabilities using a logit model.
 *
 * <p>All operations are read-only on the routing context.
 */
public final class PathSizeLogit {

    private PathSizeLogit() {}

    /**
     * Computes path-size terms for each route.
     *
     * <p>PS_i = sum over edges a in route i of (len_a / L_i) * (1 / count_of_routes_using_a)
     *
     * where L_i is the total length of route i and count_of_routes_using_a is
     * the number of routes that contain edge a.
     *
     * @param ctx   the routing context (immutable)
     * @param routes list of paths (each a list of edge ids)
     * @return path-size term for each route (same order as input)
     */
    public static List<Double> computePathSize(RoutingContext ctx, List<List<String>> routes) {
        // Count how many routes use each edge
        Map<String, Integer> edgeUsageCount = new HashMap<>();
        for (List<String> route : routes) {
            Set<String> uniqueEdges = new HashSet<>(route);
            for (String edgeId : uniqueEdges) {
                edgeUsageCount.merge(edgeId, 1, Integer::sum);
            }
        }

        List<Double> pathSizes = new ArrayList<>();
        for (List<String> route : routes) {
            double totalLength = 0.0;
            for (String edgeId : route) {
                Edge e = ctx.edgeById(edgeId);
                if (e != null) {
                    totalLength += e.lengthM();
                }
            }

            double ps = 0.0;
            if (totalLength > 0) {
                for (String edgeId : route) {
                    Edge e = ctx.edgeById(edgeId);
                    if (e != null) {
                        double count = edgeUsageCount.getOrDefault(edgeId, 1);
                        ps += (e.lengthM() / totalLength) * (1.0 / count);
                    }
                }
            }
            pathSizes.add(ps);
        }

        return pathSizes;
    }

    /**
     * Computes normalized route choice probabilities.
     *
     * <p>P(i) ∝ exp(-theta * emaCosts[i] + ln(pathSizeTerms[i]))
     *
     * @param routes        list of paths (each a list of edge ids)
     * @param pathSizeTerms path-size term for each route
     * @param emaCosts      experienced moving-average cost for each route
     * @param theta         logit dispersion parameter
     * @return normalized probabilities for each route (sums to 1.0)
     */
    public static List<Double> probabilities(List<List<String>> routes,
                                             List<Double> pathSizeTerms,
                                             List<Double> emaCosts,
                                             double theta) {
        int n = routes.size();
        double[] unnormalized = new double[n];
        double maxExp = Double.NEGATIVE_INFINITY;

        for (int i = 0; i < n; i++) {
            double ps = pathSizeTerms.get(i);
            double lnPs = ps > 0 ? Math.log(ps) : Double.NEGATIVE_INFINITY;
            double val = -theta * emaCosts.get(i) + lnPs;
            unnormalized[i] = val;
            if (val > maxExp) {
                maxExp = val;
            }
        }

        // Softmax with max-shift for numerical stability
        double[] expVals = new double[n];
        double sum = 0.0;
        for (int i = 0; i < n; i++) {
            expVals[i] = Math.exp(unnormalized[i] - maxExp);
            sum += expVals[i];
        }

        List<Double> result = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            result.add(expVals[i] / sum);
        }
        return result;
    }

    /**
     * Samples a route index from the logit distribution and returns it.
     *
     * @param routes        list of paths (each a list of edge ids)
     * @param pathSizeTerms path-size term for each route
     * @param emaCosts      experienced moving-average cost for each route
     * @param theta         logit dispersion parameter
     * @return chosen route index
     */
    public static int chooseRoute(List<List<String>> routes,
                                  List<Double> pathSizeTerms,
                                  List<Double> emaCosts,
                                  double theta) {
        List<Double> probs = probabilities(routes, pathSizeTerms, emaCosts, theta);
        double r = Math.random();
        double cumulative = 0.0;
        for (int i = 0; i < probs.size(); i++) {
            cumulative += probs.get(i);
            if (r <= cumulative) {
                return i;
            }
        }
        return probs.size() - 1;
    }
}
