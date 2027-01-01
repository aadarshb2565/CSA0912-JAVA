package com.flowcity.contract;

import java.util.List;
import java.util.Objects;

/**
 * An immutable directed road edge.
 *
 * <p>The polyline is defensively copied via {@link List#copyOf} so callers
 * cannot mutate the edge's geometry after construction.
 *
 * <p>Kept invariants: non-null {@code id}, {@code from}, {@code to}, {@code name},
 * {@code latency}, {@code state}; {@link List#copyOf} on {@code polyline};
 * {@code lanes > 0} and {@code lengthM > 0}. {@code kph} range and coordinate
 * finiteness are not asserted here.
 */
public record Edge(String id, String from, String to, String name, List<Point> polyline,
                   double lengthM, int lanes, double kph, LatencySpec latency, EdgeState state) {
    public Edge {
        id = Objects.requireNonNull(id, "id");
        from = Objects.requireNonNull(from, "from");
        to = Objects.requireNonNull(to, "to");
        name = Objects.requireNonNull(name, "name");
        latency = Objects.requireNonNull(latency, "latency");
        state = Objects.requireNonNull(state, "state");
        polyline = List.copyOf(polyline);
        if (lanes <= 0) {
            throw new IllegalArgumentException("lanes must be positive");
        }
        if (!(lengthM > 0)) {
            throw new IllegalArgumentException("lengthM must be positive");
        }
    }
}
