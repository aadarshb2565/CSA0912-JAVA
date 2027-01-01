package com.flowcity.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flowcity.contract.JournalEvent;
import com.flowcity.contract.RunMode;
import com.flowcity.contract.SignalMode;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies the journal ring buffer holds at most 4096 events.
 */
class JournalRingBufferTest {

    @Test
    void journalHoldsLast4096Events() {
        SimulationEngineImpl engine = new SimulationEngineImpl(
            buildGraph(), RunMode.REFERENCE, SignalMode.FIXED_TIME);

        int totalEvents = 5000;
        for (int i = 0; i < totalEvents; i++) {
            engine.recordJournalEvent(new JournalEvent.TxnAbort(i, i / 30.0));
        }

        List<JournalEvent> events = engine.journalSince(0);
        assertEquals(4096, events.size(),
            "Journal ring buffer should hold exactly 4096 events after 5000 writes");
    }

    private com.flowcity.contract.RoadGraph buildGraph() {
        com.flowcity.contract.Node S = new com.flowcity.contract.Node("S", 0, 0, "S", 0, false);
        com.flowcity.contract.Node T = new com.flowcity.contract.Node("T", 100, 0, "T", 0, false);
        com.flowcity.contract.Edge eST = new com.flowcity.contract.Edge(
            "eST", "S", "T", "ST",
            List.of(new com.flowcity.contract.Point(0, 0), new com.flowcity.contract.Point(100, 0)),
            100, 2, 70, new com.flowcity.contract.LatencySpec.Constant(0.5),
            com.flowcity.contract.EdgeState.OPEN);
        return new com.flowcity.contract.RoadGraph(
            "test", "test", "attr",
            List.of(S, T), List.of(eST), List.of(),
            4000.0, 4.0,
            new com.flowcity.contract.Bounds(0, 0, 100, 100));
    }
}
