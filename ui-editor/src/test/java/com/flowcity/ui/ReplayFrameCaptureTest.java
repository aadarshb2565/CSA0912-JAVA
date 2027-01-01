package com.flowcity.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.CarSnap;
import com.flowcity.contract.CarState;
import com.flowcity.contract.EdgeSnap;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.Metrics;
import com.flowcity.contract.ParkingSnap;
import com.flowcity.contract.SignalSnap;
import com.flowcity.contract.WorldSnapshot;
import com.flowcity.contract.Node;
import com.flowcity.contract.RoadGraph;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Tests for FrameRecorder: verifies 10 Hz capture rate and rolling buffer.
 */
class ReplayFrameCaptureTest {

    /** Build a minimal WorldSnapshot at the given sim time. */
    private static WorldSnapshot snapshotAt(double simTime, long tick) {
        List<EdgeSnap> edges = new ArrayList<>();
        edges.add(new EdgeSnap("SV", EdgeState.OPEN, 1000.0, 5, 15.0, 0, 5.0));
        edges.add(new EdgeSnap("VT", EdgeState.OPEN, 800.0, 3, 12.0, 0, 18.0));

        List<CarSnap> cars = new ArrayList<>();
        cars.add(new CarSnap(1, "SV", 0, 10.0, 12.0, 14.0, CarState.DRIVING, 0, 0, -1, null, -1));

        List<SignalSnap> signals = new ArrayList<>();
        signals.add(new SignalSnap("S", "", true));

        List<ParkingSnap> parking = new ArrayList<>();
        parking.add(new ParkingSnap("S", 2, 60));

        Metrics metrics = new Metrics(25.0, 3000.0, 1.5, false, 0, 0.0, 0, 5.0, 1, 0, false);

        return new WorldSnapshot(tick, simTime, 1L, edges, cars, signals, parking, metrics);
    }

    @Test
    void capturesTenFramesPerSimulatedSecond() {
        FrameRecorder recorder = new FrameRecorder();
        RoadGraph graph = dummyGraph();

        // Simulate 2 seconds of sim time at 10 Hz -> expect 20 frames
        double dt = 0.01; // 10 ms per update call (~100 calls per sim second)
        for (double t = 0.0; t < 2.0; t += dt) {
            WorldSnapshot snap = snapshotAt(t, (long) (t * 30.0));
            recorder.update(snap, graph, t, dt);
        }

        // At 10 Hz over 2 sim seconds: expect about 20 frames
        int count = recorder.size();
        assertTrue(count >= 18 && count <= 22,
            "Expected ~20 frames for 2 sim seconds at 10 Hz, got " + count);
    }

    @Test
    void rollingBufferDiscardsAfter300Frames() {
        FrameRecorder recorder = new FrameRecorder();
        RoadGraph graph = dummyGraph();

        // Capture more than 300 frames: 30+ sim seconds at 10 Hz = 300+ frames
        double dt = 0.01;
        for (double t = 0.0; t < 31.0; t += dt) { // 31 sim seconds -> ~310 frames at 10 Hz
            WorldSnapshot snap = snapshotAt(t, (long) (t * 30.0));
            recorder.update(snap, graph, t, dt);
        }

        int count = recorder.size();
        assertEquals(300, count,
            "Rolling buffer should cap at 300 frames, got " + count);
    }

    @Test
    void framesAreInChronologicalOrder() {
        FrameRecorder recorder = new FrameRecorder();
        RoadGraph graph = dummyGraph();

        double dt = 0.05;
        for (double t = 0.0; t < 1.0; t += dt) {
            WorldSnapshot snap = snapshotAt(t, (long) (t * 30.0));
            recorder.update(snap, graph, t, dt);
        }

        List<ReplayFrame> frames = recorder.frames();
        for (int i = 1; i < frames.size(); i++) {
            assertTrue(frames.get(i).simTime() >= frames.get(i - 1).simTime(),
                "Frames should be in chronological order");
        }
    }

    @Test
    void clearResetsBuffer() {
        FrameRecorder recorder = new FrameRecorder();
        RoadGraph graph = dummyGraph();

        WorldSnapshot snap = snapshotAt(0.0, 0L);
        recorder.update(snap, graph, 0.0, 0.1);
        assertTrue(recorder.size() > 0);

        recorder.clear();
        assertEquals(0, recorder.size());
    }

    private static RoadGraph dummyGraph() {
        List<Node> nodes = new ArrayList<>();
        nodes.add(new Node("S", 0.0, 1820.0, "S", 60, true));
        nodes.add(new Node("T", 7800.0, 1820.0, "T", 60, true));

        List<com.flowcity.contract.Edge> edges = new ArrayList<>();
        edges.add(new com.flowcity.contract.Edge("SV", "S", "V", "SV",
            List.of(), 3900.0, 2, 70.0,
            new com.flowcity.contract.LatencySpec.Linear(250.0), EdgeState.OPEN));
        edges.add(new com.flowcity.contract.Edge("VT", "V", "T", "VT",
            List.of(), 3900.0, 3, 50.0,
            new com.flowcity.contract.LatencySpec.Constant(18.0), EdgeState.OPEN));

        List<com.flowcity.contract.OdPair> odPairs = new ArrayList<>();
        odPairs.add(new com.flowcity.contract.OdPair("S", "T", 1.0));

        return new RoadGraph("test", "Test", "Test", nodes, edges, odPairs,
            4000.0, 4.0, new com.flowcity.contract.Bounds(0, 0, 7800, 3640));
    }
}
