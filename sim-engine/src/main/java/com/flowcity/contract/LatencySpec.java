package com.flowcity.contract;

/**
 * Immutable specification of an edge's latency (travel-time) function.
 *
 * <p>Three forms are supported (SPEC section 4): {@link Constant}, {@link Linear},
 * {@link Bpr}. Implementations are nested records; permits are implicit.
 *
 * <p>No range validation is asserted here: latency-component ranges are policy
 * enforced by the simulation layer, not by the shared contract DTO. (For example,
 * {@code EdgeSnap.latencyMin} may be {@link Double#POSITIVE_INFINITY} for a
 * {@link EdgeState#REMOVED} edge.)
 */
public sealed interface LatencySpec {

    /**
     * Constant latency independent of flow.
     *
     * @param t0Min fixed travel time in minutes.
     */
    record Constant(double t0Min) implements LatencySpec {
    }

    /**
     * Linear latency rising with flow.
     *
     * @param divisor flow divisor.
     */
    record Linear(double divisor) implements LatencySpec {
    }

    /**
     * BPR (Bureau of Public Roads) latency curve.
     *
     * @param t0Min       free-flow travel time in minutes.
     * @param capacityVph edge capacity in vehicles per hour.
     */
    record Bpr(double t0Min, double capacityVph) implements LatencySpec {
    }
}
