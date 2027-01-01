package com.flowcity.ui;

import com.flowcity.contract.Command;
import com.flowcity.contract.RoadGraph;

import java.util.List;

/**
 * State and logic for the replay scrubber UI.
 *
 * <p>The scrubber is a horizontal slider at the bottom of the screen. When
 * dragged, it pauses the simulation and overrides rendering to draw from the
 * selected replay frame instead of the live snapshot.
 */
public class ReplayScrubber {

    private final FrameRecorder recorder;
    private RoadGraph graph;

    private boolean scrubbing = false;
    private float scrubPosition = 0f; // 0.0 = oldest, 1.0 = newest
    private int selectedFrameIndex = -1;

    public ReplayScrubber(FrameRecorder recorder, RoadGraph graph) {
        this.recorder = recorder;
        this.graph = graph;
    }

    /** Updates the graph reference (called when a new map is loaded). */
    public void setGraph(RoadGraph graph) {
        this.graph = graph;
    }

    /** Returns true when the user is actively scrubbing. */
    public boolean isScrubbing() {
        return scrubbing;
    }

    /** Returns the frame to render when scrubbing, or null if not scrubbing. */
    public ReplayFrame getScrubFrame() {
        if (!scrubbing || recorder.size() == 0) return null;
        int idx = Math.min(Math.max((int) (scrubPosition * (recorder.size() - 1)), 0),
            recorder.size() - 1);
        selectedFrameIndex = idx;
        return recorder.frames().get(idx);
    }

    /** Returns the index of the currently selected frame, or -1. */
    public int selectedFrameIndex() {
        return selectedFrameIndex;
    }

    /**
     * Called when the user drags the scrubber handle. {@code x} is the
     * handle's horizontal position in screen coordinates; {@code width} is
     * the full slider track width.
     */
    public void onDrag(float x, float width) {
        scrubbing = true;
        scrubPosition = Math.max(0f, Math.min(1f, x / width));
    }

    /** Call once per frame while scrubbing to submit Pause command. */
    public void pauseSimulation() {
        // Submitted by the screen via engine.submit(new Command.Pause())
    }

    /** Resume live simulation and clear the scrubber offset. */
    public void returnToLive() {
        scrubbing = false;
        scrubPosition = 0f;
        selectedFrameIndex = -1;
    }

    /** Returns the scrubber handle X position as a fraction of track width. */
    public float handlePosition() {
        return scrubPosition;
    }
}
