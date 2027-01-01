package com.flowcity.contract;

import java.util.Objects;

/**
 * An immutable per-car snapshot for rendering and inspection.
 *
 * <p>Conventions:
 * <ul>
 *   <li>{@code edgeId} is {@code null} when {@linkplain #state() state} is {@link
 *       CarState#PARKED}; {@code parkedNodeId} and {@code parkSlot} are meaningful
 *       only when parked (otherwise {@code null} / {@code -1}).</li>
 *   <li>{@code hop} is {@code -1} when the car is not part of an active shockwave.</li>
 * </ul>
 *
 * <p>Kept invariant: non-null {@code state}. {@code edgeId} and {@code parkedNodeId}
 * accept {@code null}; {@code hop} and {@code parkSlot} accept {@code -1}. No
 * range checks are asserted on position/speed/lane/route fields here.
 */
public record CarSnap(int id, String edgeId, int lane, double prevPosM, double posM,
                      double speedMps, CarState state, int routeIdx, int flashTicks,
                      int hop, String parkedNodeId, int parkSlot) {
    public CarSnap {
        state = Objects.requireNonNull(state, "state");
    }
}
