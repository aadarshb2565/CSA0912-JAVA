package com.flowcity.contract;

import java.util.Objects;

/**
 * An immutable per-edge metrics snapshot for rendering and analysis.
 *
 * <p>Conventions:
 * <ul>
 *   <li>{@code latencyMin} may be {@link Double#POSITIVE_INFINITY} for a
 *       {@link EdgeState#REMOVED} edge (SPEC section 4); no upper bound is
 *       asserted here.</li>
 * </ul>
 *
 * <p>Kept invariant: non-null {@code id} and {@code state}. All double fields
 * (including {@code NaN}) are accepted, since {@code NaN} means "not yet
 * measurable" pre-warm-up.
 */
public record EdgeSnap(String id, EdgeState state, double flowVph, int count,
                       double meanSpeedMps, int jamCount, double latencyMin) {
    public EdgeSnap {
        id = Objects.requireNonNull(id, "id");
        state = Objects.requireNonNull(state, "state");
    }
}
