package com.flowcity.contract;

import java.util.Objects;

/**
 * A command submitted to the simulation engine via {@link SimulationEngine#submit}.
 *
 * <p>Commands are the only way to mutate simulation state (SPEC section 10:
 * UI thread -> MPSC command queue -> engine drains at tick boundary -> phases).
 * The UI never touches engine internals; it only submits commands.
 *
 * <p>All implementations are nested records, so the {@code permits} clause is
 * implicit.
 */
public sealed interface Command {

    /** Load a built-in preset by id (e.g. the Braess preset). */
    record LoadPreset(String id) implements Command {
        public LoadPreset {
            id = Objects.requireNonNull(id, "id");
            if (id.isBlank()) {
                throw new IllegalArgumentException("id must not be blank");
            }
        }
    }

    /** Load a full road graph, replacing the current topology. */
    record LoadMap(RoadGraph graph) implements Command {
        public LoadMap {
            graph = Objects.requireNonNull(graph, "graph");
        }
    }

    /** Add a new road between two nodes. */
    record AddRoad(String from, String to, int lanes, double kph, LatencySpec latency)
            implements Command {
        public AddRoad {
            from = Objects.requireNonNull(from, "from");
            to = Objects.requireNonNull(to, "to");
            latency = Objects.requireNonNull(latency, "latency");
            if (lanes <= 0) {
                throw new IllegalArgumentException("lanes must be positive");
            }
            if (!(kph > 0)) {
                throw new IllegalArgumentException("kph must be positive");
            }
        }
    }

    /** Mark an edge for removal (CLOSING -> REMOVED once drained). */
    record RemoveRoad(String edgeId) implements Command {
        public RemoveRoad {
            edgeId = Objects.requireNonNull(edgeId, "edgeId");
        }
    }

    /** Reopen a REMOVED edge (reopens a reverse twin if one exists). */
    record ReopenRoad(String edgeId) implements Command {
        public ReopenRoad {
            edgeId = Objects.requireNonNull(edgeId, "edgeId");
        }
    }

    /** Undo the last topology change (add / remove / reopen). */
    record Undo() implements Command {}

    /** Set the demand slider value in vehicles per hour. */
    record SetDemand(double vph) implements Command {
        public SetDemand {
            if (!(vph >= 0)) {
                throw new IllegalArgumentException("vph must be non-negative");
            }
        }
    }

    /** Set the route-choice logit theta. */
    record SetTheta(double theta) implements Command {
        public SetTheta {
            if (!(theta > 0)) {
                throw new IllegalArgumentException("theta must be positive");
            }
        }
    }

    /** Set the simulation time scale. */
    record SetTimeScale(double scale) implements Command {
        public SetTimeScale {
            if (!(scale > 0)) {
                throw new IllegalArgumentException("scale must be positive");
            }
        }
    }

    /** Set the run mode. */
    record SetRunMode(RunMode mode) implements Command {
        public SetRunMode {
            mode = Objects.requireNonNull(mode, "mode");
        }
    }

    /** Set the signal control mode. */
    record SetSignalMode(SignalMode mode) implements Command {
        public SetSignalMode {
            mode = Objects.requireNonNull(mode, "mode");
        }
    }

    /** Pause the simulation clock. */
    record Pause() implements Command {}

    /** Resume the simulation clock. */
    record Resume() implements Command {}

    /** Step the simulation by one tick (only meaningful when paused). */
    record Step() implements Command {}
}
