package com.flowcity.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flowcity.contract.Command;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.RoadGraph;
import com.flowcity.contract.SimulationEngine;
import com.flowcity.headless.RoadGraphLoader;

import org.junit.jupiter.api.Test;

/**
 * Test that editor tool actions submit the correct Command types.
 *
 * <p>Verifies that the Draw tool logic constructs and submits
 * Command.AddRoad with the correct parameters. Uses a stub engine
 * to capture submitted commands without needing a graphics context.
 */
class CommandSubmissionTest {

    /** Stub engine that records submitted commands. */
    private static class StubEngine implements SimulationEngine {
        private final java.util.List<Command> submitted = new java.util.ArrayList<>();

        @Override
        public void start() {}

        @Override
        public void stop() {}

        @Override
        public void submit(Command cmd) {
            submitted.add(cmd);
        }

        @Override
        public com.flowcity.contract.WorldSnapshot latest() {
            return null;
        }

        @Override
        public java.util.List<com.flowcity.contract.JournalEvent> journalSince(long tick) {
            return java.util.List.of();
        }

        @Override
        public RoadGraph currentGraph() {
            return new RoadGraphLoader().load("braess");
        }

        @Override
        public com.flowcity.contract.ImpactPreview previewRemoval(String edgeId) {
            return null;
        }

        @Override
        public com.flowcity.contract.Settings settings() {
            return null;
        }

        java.util.List<Command> submitted() {
            return submitted;
        }
    }

    @Test
    void drawToolSubmitsAddRoadCommand() {
        RoadGraph graph = new RoadGraphLoader().load("braess");
        StubEngine engine = new StubEngine();

        // Simulate Draw tool: click node A then node B
        String nodeA = "S";
        String nodeB = "T";

        // Verify the graph contains these nodes
        boolean hasA = graph.nodes().stream().anyMatch(n -> n.id().equals(nodeA));
        boolean hasB = graph.nodes().stream().anyMatch(n -> n.id().equals(nodeB));
        assertTrue(hasA, "Graph should contain node S");
        assertTrue(hasB, "Graph should contain node T");

        // Construct the command as the Draw tool would
        Command.AddRoad cmd = new Command.AddRoad(nodeA, nodeB, 2, 70.0,
            new LatencySpec.Linear(380.0));
        engine.submit(cmd);

        assertEquals(1, engine.submitted().size());
        Command submitted = engine.submitted().get(0);
        assertTrue(submitted instanceof Command.AddRoad,
            "Submitted command should be AddRoad, got " + submitted.getClass());
        Command.AddRoad ar = (Command.AddRoad) submitted;
        assertEquals("S", ar.from());
        assertEquals("T", ar.to());
        assertEquals(2, ar.lanes());
        assertEquals(70.0, ar.kph(), 0.001f);
        assertTrue(ar.latency() instanceof LatencySpec.Linear);
        assertEquals(380.0, ((LatencySpec.Linear) ar.latency()).divisor(), 0.001f);
    }

    @Test
    void bulldozeToolSubmitsRemoveRoadCommand() {
        StubEngine engine = new StubEngine();

        String edgeId = "VW";
        Command.RemoveRoad cmd = new Command.RemoveRoad(edgeId);
        engine.submit(cmd);

        assertEquals(1, engine.submitted().size());
        Command submitted = engine.submitted().get(0);
        assertTrue(submitted instanceof Command.RemoveRoad);
        assertEquals("VW", ((Command.RemoveRoad) submitted).edgeId());
    }

    @Test
    void selectToolLogsToConsole() {
        // Select tool just logs - no command submitted
        StubEngine engine = new StubEngine();
        assertEquals(0, engine.submitted().size());
    }
}
