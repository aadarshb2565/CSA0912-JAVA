package com.flowcity.contract;

import java.util.Objects;

/**
 * An immutable road node (junction or terminal) in the network.
 *
 * <p>{@code parkingCapacity} is the number of cars that may park at the node
 * (preset terminals use 60 per SPEC section 6). A signalised node hosts traffic
 * signals.
 *
 * <p>Kept invariants: non-null {@code id}/{@code name}, and {@code parkingCapacity >= 0}.
 * Coordinate finiteness is not asserted here.
 */
public record Node(String id, double x, double y, String name, int parkingCapacity,
                   boolean signalised) {
    public Node {
        id = Objects.requireNonNull(id, "id");
        name = Objects.requireNonNull(name, "name");
        if (parkingCapacity < 0) {
            throw new IllegalArgumentException("parkingCapacity must be non-negative");
        }
    }
}
