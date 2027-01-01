package com.flowcity.sim;

import com.flowcity.contract.Edge;
import com.flowcity.contract.LatencySpec;
import java.util.ArrayList;
import java.util.List;

/**
 * Mutable per-edge state. Internal to the simulation engine.
 * Owned by the edge-update phase of the tick loop (SPEC section 10).
 */
class EdgeState {
    final Edge edge;
    final List<Car> cars = new ArrayList<>();
    double flowVph;
    int count;
    double smoothedCount;
    double meanSpeedMps;
    double latencyMin;

    EdgeState(Edge edge) {
        this.edge = edge;
        this.latencyMin = computeLatency(0.0);
        this.flowVph = 0.0;
        this.count = 0;
        this.smoothedCount = 0.0;
        this.meanSpeedMps = 0.0;
    }

    double computeLatency(double flowVph) {
        LatencySpec spec = edge.latency();
        if (spec instanceof LatencySpec.Constant c) {
            return c.t0Min();
        } else if (spec instanceof LatencySpec.Linear l) {
            double jam = Math.floor(edge.lanes() * edge.lengthM() / 7.5);
            double k = Math.max(0, Math.min(count / jam, 0.98));
            double v0 = edge.kph() / 3.6 * (1.0 - k);
            double freeFlowMin = edge.lengthM() / 1000.0 / edge.kph() * 60.0;
            return Math.max(flowVph / l.divisor(), Math.max(freeFlowMin, 0.05));
        } else if (spec instanceof LatencySpec.Bpr b) {
            double ratio = flowVph / b.capacityVph();
            return b.t0Min() * (1.0 + 0.15 * Math.pow(ratio, 4.0));
        }
        return 0.0;
    }
}
