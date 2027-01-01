package com.flowcity.contract;

/**
 * The lifecycle state of an edge in the topology state machine (SPEC section 5).
 *
 * <ul>
 *   <li>{@code OPEN}: cars may enter and traverse the edge.</li>
 *   <li>{@code CLOSING}: entry is blocked immediately; on-edge cars drive to the far node.</li>
 *   <li>{@code REMOVED}: the edge is gone from the graph (shown as a faint dashed ghost).</li>
 * </ul>
 */
public enum EdgeState {
    OPEN,
    CLOSING,
    REMOVED
}
