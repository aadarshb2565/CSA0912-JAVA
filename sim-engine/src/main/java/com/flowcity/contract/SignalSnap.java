package com.flowcity.contract;

import java.util.Objects;

/**
 * An immutable per-approach signal snapshot.
 *
 * <p>{@code green} indicates whether the approach edge currently has a green light.
 */
public record SignalSnap(String nodeId, String approachEdgeId, boolean green) {
    public SignalSnap {
        nodeId = Objects.requireNonNull(nodeId, "nodeId");
        approachEdgeId = Objects.requireNonNull(approachEdgeId, "approachEdgeId");
    }
}
