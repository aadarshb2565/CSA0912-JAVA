package com.flowcity.contract;

import java.util.List;

/**
 * The immutable-contract face of the traffic engine.
 *
 * <p>sim-engine owns only shared, immutable contracts and zero logic (SPEC
 * section 2). This interface declares the operations; the implementation lives
 * in core-stm. All mutation funnels through {@link #submit(Command)} so the UI
 * never touches engine internals directly.
 *
 * <p>Sanctioned cross-module use: {@code com.flowcity.analysis} (Prompt 07) is
 * stateless and may be called by ui-editor against the immutable
 * {@link RoadGraph} returned by {@link #currentGraph()}. That is the only direct
 * use of core-stm classes by the UI; all mutation still goes through
 * {@link #submit(Command)}.
 */
public interface SimulationEngine {

    /** Start the engine and its scheduler. */
    void start();

    /** Stop the engine and release resources. */
    void stop();

    /**
     * Submit a command to the MPSC command queue; the engine drains it at the
     * next tick boundary.
     */
    void submit(Command cmd);

    /** Return the latest world snapshot; never {@code null} after {@link #start}. */
    WorldSnapshot latest();

    /** Return journal events strictly after the given tick. */
    List<JournalEvent> journalSince(long tick);

    /**
     * Return an immutable copy of the current road graph, for chart/hunter/inspector.
     */
    RoadGraph currentGraph();

    /** Predict the impact of removing the given edge. */
    ImpactPreview previewRemoval(String edgeId);

    /** Return the current simulation settings. */
    Settings settings();
}
