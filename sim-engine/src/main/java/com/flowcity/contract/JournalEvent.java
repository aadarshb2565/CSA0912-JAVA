package com.flowcity.contract;

import java.util.Map;
import java.util.Objects;

/**
 * An immutable journal event recorded by the engine (ring buffer of 4096 events).
 *
 * <p>Every event carries {@code tick} and {@code simTime} as its first two
 * components (SPEC section 10). Events are the UI's read-only view of history.
 *
 * <p>All implementations are nested records, so the {@code permits} clause is
 * implicit.
 */
public sealed interface JournalEvent {

    long tick();

    double simTime();

    /** A transaction abort during an STM commit attempt. */
    record TxnAbort(long tick, double simTime) implements JournalEvent {}

    /** A car rerouted to a new node. */
    record Reroute(long tick, double simTime, int carId, String nodeId)
            implements JournalEvent {
        public Reroute {
            nodeId = Objects.requireNonNull(nodeId, "nodeId");
        }
    }

    /** The graph version was bumped after a topology commit. */
    record GraphVersionBump(long tick, double simTime, long version) implements JournalEvent {}

    /** An edge entered CLOSING state. */
    record RoadClosing(long tick, double simTime, String edgeId, int onEdgeCount)
            implements JournalEvent {
        public RoadClosing {
            edgeId = Objects.requireNonNull(edgeId, "edgeId");
            if (onEdgeCount < 0) {
                throw new IllegalArgumentException("onEdgeCount must be non-negative");
            }
        }
    }

    /** An edge was REMOVED from the graph. */
    record RoadRemoved(long tick, double simTime, String edgeId) implements JournalEvent {
        public RoadRemoved {
            edgeId = Objects.requireNonNull(edgeId, "edgeId");
        }
    }

    /** An edge was added to the graph. */
    record RoadAdded(long tick, double simTime, String edgeId) implements JournalEvent {
        public RoadAdded {
            edgeId = Objects.requireNonNull(edgeId, "edgeId");
        }
    }

    /** A car was parked at a node. */
    record CarParked(long tick, double simTime, int carId, String nodeId) implements JournalEvent {
        public CarParked {
            nodeId = Objects.requireNonNull(nodeId, "nodeId");
        }
    }

    /** A parked car resumed driving. */
    record CarResumed(long tick, double simTime, int carId, String nodeId) implements JournalEvent {
        public CarResumed {
            nodeId = Objects.requireNonNull(nodeId, "nodeId");
        }
    }

    /** A shockwave began propagating from an edge. */
    record ShockwaveStarted(long tick, double simTime, double x, double y, String edgeName,
                            Map<String, Integer> nodeHops, int maxHop, double avgEdgeLenM,
                            int invalidatedCount) implements JournalEvent {
        public ShockwaveStarted {
            edgeName = Objects.requireNonNull(edgeName, "edgeName");
            nodeHops = Map.copyOf(nodeHops);
        }
    }
}
