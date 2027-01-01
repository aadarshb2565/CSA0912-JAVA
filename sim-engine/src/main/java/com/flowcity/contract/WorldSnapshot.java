package com.flowcity.contract;

import java.util.List;
import java.util.Objects;

/**
 * An immutable snapshot of the entire simulation world at a given tick.
 *
 * <p>Published via {@code AtomicReference} and read by the UI at 60 fps without
 * locking. All list fields are defensively copied via {@link List#copyOf} so the
 * snapshot is genuinely immutable and safe for concurrent publication.
 */
public record WorldSnapshot(long tick, double simTime, long graphVersion,
                            List<EdgeSnap> edges, List<CarSnap> cars,
                            List<SignalSnap> signals, List<ParkingSnap> parking,
                            Metrics metrics) {
    public WorldSnapshot {
        edges = List.copyOf(edges);
        cars = List.copyOf(cars);
        signals = List.copyOf(signals);
        parking = List.copyOf(parking);
        metrics = Objects.requireNonNull(metrics, "metrics");
    }
}
