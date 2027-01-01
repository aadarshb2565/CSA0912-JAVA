package com.flowcity.ui;

import com.flowcity.contract.CarSnap;
import com.flowcity.contract.EdgeSnap;
import com.flowcity.contract.WorldSnapshot;
import com.flowcity.contract.Node;
import com.flowcity.contract.RoadGraph;

import java.util.ArrayList;
import java.util.List;

/**
 * Records replay frames at 10 Hz from the live simulation snapshot.
 *
 * <p>Maintains a rolling buffer of the last 300 frames (30 seconds at
 * 10 Hz). Older frames are discarded to bound memory usage.
 *
 * <p>All capture logic is purely functional on the input snapshot; no engine
 * state is mutated.
 */
public class FrameRecorder {

    private static final int MAX_FRAMES = 300; // 30 seconds at 10 Hz
    private static final double CAPTURE_INTERVAL_S = 0.1; // 10 Hz

    private final List<ReplayFrame> buffer = new ArrayList<>(MAX_FRAMES);
    private int lastCaptureSlot = -1; // simTime slot index of last captured frame

    /**
     * Advances the recorder based on {@code simTime} (not wall-clock).
     * Captures a frame when simTime crosses the next 0.1s boundary.
     *
     * @param snap      the latest world snapshot
     * @param graph     the road graph (for edge geometry → screen position)
     * @param simTime   current simulation time in seconds
     * @param deltaSec  wall-clock seconds since last call (unused, kept for API compat)
     */
    public void update(WorldSnapshot snap, RoadGraph graph, double simTime, double deltaSec) {
        int slot = (int) Math.floor(simTime / CAPTURE_INTERVAL_S);
        if (slot > lastCaptureSlot) {
            lastCaptureSlot = slot;
            capture(snap, graph);
        }
    }

    private void capture(WorldSnapshot snap, RoadGraph graph) {
        List<ReplayFrame.CarFrame> carFrames = new ArrayList<>(snap.cars().size());
        for (var car : snap.cars()) {
            float x = 0f, y = 0f, angle = 0f, speed = (float) car.speedMps();

            if (car.edgeId() != null) {
                com.flowcity.contract.Edge edge = findEdge(graph, car.edgeId());
                if (edge != null && edge.polyline().size() >= 2) {
                    var poly = edge.polyline();
                    float t = clamp((float) (car.posM() / edge.lengthM()), 0f, 1f);
                    int idx = Math.min((int) (t * (poly.size() - 1)), poly.size() - 2);
                    var p1 = poly.get(idx);
                    var p2 = poly.get(idx + 1);
                    x = (float) p1.x() + (float) ((float) p2.x() - (float) p1.x()) * t;
                    y = (float) p1.y() + (float) ((float) p2.y() - (float) p1.y()) * t;
                    angle = (float) Math.atan2(p2.y() - p1.y(), p2.x() - p1.x());
                }
            }

            carFrames.add(new ReplayFrame.CarFrame(car.id(), x, y, angle, speed));
        }

        List<ReplayFrame.EdgeFrame> edgeFrames = new ArrayList<>(snap.edges().size());
        for (var es : snap.edges()) {
            edgeFrames.add(new ReplayFrame.EdgeFrame(es.id(), es.state()));
        }

        buffer.add(new ReplayFrame(snap.simTime(), carFrames, edgeFrames));

        if (buffer.size() > MAX_FRAMES) {
            buffer.remove(0);
        }
    }

    /** Returns an immutable copy of the recorded frames (oldest first). */
    public List<ReplayFrame> frames() {
        return List.copyOf(buffer);
    }

    /** Number of frames currently in the buffer. */
    public int size() {
        return buffer.size();
    }

    /** Clears the buffer. */
    public void clear() {
        buffer.clear();
        lastCaptureSlot = -1;
    }

    private static com.flowcity.contract.Edge findEdge(RoadGraph graph, String id) {
        for (var e : graph.edges()) {
            if (e.id().equals(id)) return e;
        }
        return null;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
