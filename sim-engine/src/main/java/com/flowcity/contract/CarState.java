package com.flowcity.contract;

/**
 * The lifecycle state of a car in the simulation.
 *
 * <ul>
 *   <li>{@code DRIVING}: the car is on an edge, following IDM car-following.</li>
 *   <li>{@code STRANDED}: the car's destination is unreachable after a road removal.</li>
 *   <li>{@code PARKED}: the car is parked at a node, off-lane, never blocking.</li>
 * </ul>
 */
public enum CarState {
    DRIVING,
    STRANDED,
    PARKED
}
