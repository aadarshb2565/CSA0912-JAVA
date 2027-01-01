package com.flowcity.contract;

/**
 * Immutable prediction of the impact of removing a given edge.
 *
 * <p>Produced by {@link SimulationEngine#previewRemoval(String)} and used by the
 * Paradox Hunter and chart panels. All component counts are accepted as-is; no
 * range checks are asserted here.
 */
public record ImpactPreview(int onEdgeCount, int affectedRoutes, int predictedStranded) {
}
