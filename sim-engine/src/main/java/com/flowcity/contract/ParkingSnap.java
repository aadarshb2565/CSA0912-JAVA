package com.flowcity.contract;

import java.util.Objects;

/**
 * An immutable per-node parking snapshot.
 *
 * <p>{@code count} is the number of parked cars at the node; {@code capacity} is
 * the node's parking capacity (40 per node default, 60 for preset terminals per
 * SPEC section 6).
 *
 * <p>Kept invariants: non-null {@code nodeId} and {@code capacity >= 0}.
 * {@code count} range is not asserted here.
 */
public record ParkingSnap(String nodeId, int count, int capacity) {
    public ParkingSnap {
        nodeId = Objects.requireNonNull(nodeId, "nodeId");
        if (capacity < 0) {
            throw new IllegalArgumentException("capacity must be non-negative");
        }
    }
}
