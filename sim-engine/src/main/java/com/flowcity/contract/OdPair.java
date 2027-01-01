package com.flowcity.contract;

import java.util.Objects;

/**
 * An immutable origin-destination pair with a demand share.
 *
 * <p>{@code share} is the fraction of total demand for this OD pair. No
 * shares-sum-to-1.0 assertion is made here: that is a global MSA/analysis
 * invariant, not a per-instance DTO invariant, and analysis sweeps may use
 * other values.
 */
public record OdPair(String origin, String dest, double share) {
    public OdPair {
        origin = Objects.requireNonNull(origin, "origin");
        dest = Objects.requireNonNull(dest, "dest");
    }
}
