package com.flowcity.contract;

/**
 * Immutable rolling measurement results for the current simulation state.
 *
 * <p>Conventions:
 * <ul>
 *   <li>{@code measuredCommuteMin}, {@code throughputVph}, {@code relativeGapPct},
 *       {@code abortsPerSec} and {@code tickP95Ms} are {@code NaN} when "not yet
 *       measurable" (pre-warm-up); the UI renders an em dash for {@code NaN}.</li>
 *   <li>{@code equilibrium} is {@code true} when the relative gap is below 2% after warm-up.</li>
 *   <li>{@code saturated} indicates demand exceeds sustainable throughput.</li>
 * </ul>
 *
 * <p>All fields are primitives or booleans; no defensive copying is needed.
 */
public record Metrics(double measuredCommuteMin, double throughputVph, double relativeGapPct,
                      boolean equilibrium, long abortsTotal, double abortsPerSec,
                      long retriesTotal, double tickP95Ms, int activeCars,
                      int parkedCars, boolean saturated) {
}
