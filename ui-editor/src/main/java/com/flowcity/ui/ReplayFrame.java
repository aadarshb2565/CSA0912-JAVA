package com.flowcity.ui;

import com.flowcity.contract.EdgeState;

import java.util.List;

/**
 * A single replay frame captured at 10 Hz. Lightweight (primitive fields and
 * compact records) to avoid GC spikes during continuous recording.
 *
 * <p>Car positions (x, y) are computed at capture time from edge polylines so
 * the replay renderer does not need the RoadGraph.
 */
public record ReplayFrame(
    double simTime,
    List<CarFrame> cars,
    List<EdgeFrame> edges
) {

    /** A car's state at a replay frame. */
    public record CarFrame(int id, float x, float y, float angle, float speed) {}

    /** An edge's state at a replay frame. */
    public record EdgeFrame(String id, EdgeState state) {}
}
