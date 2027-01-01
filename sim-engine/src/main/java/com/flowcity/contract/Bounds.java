package com.flowcity.contract;

/**
 * An immutable axis-aligned bounding box in world space, measured in metres.
 *
 * <p>Structural invariant: {@code minX < maxX} and {@code minY < maxY}, so the
 * box always describes a non-degenerate region. Coordinate finiteness is not
 * asserted here; that policy belongs to the simulation layer.
 */
public record Bounds(double minX, double minY, double maxX, double maxY) {
    public Bounds {
        if (minX >= maxX) {
            throw new IllegalArgumentException("minX must be strictly less than maxX");
        }
        if (minY >= maxY) {
            throw new IllegalArgumentException("minY must be strictly less than maxY");
        }
    }
}
