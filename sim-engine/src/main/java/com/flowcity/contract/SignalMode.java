package com.flowcity.contract;

/**
 * The signal-control mode for junctions.
 *
 * <ul>
 *   <li>{@code FIXED_TIME}: fixed cycle with lane-proportional green split (default).</li>
 *   <li>{@code RESERVATION}: one STM Ref slot per junction (showcase feature, not default).</li>
 *   <li>{@code PRIORITY}: priority-based signal control.</li>
 * </ul>
 */
public enum SignalMode {
    FIXED_TIME,
    RESERVATION,
    PRIORITY
}
