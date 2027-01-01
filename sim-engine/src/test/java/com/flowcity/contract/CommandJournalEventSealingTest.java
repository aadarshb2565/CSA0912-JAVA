package com.flowcity.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Verifies the sealed {@link Command} and {@link JournalEvent} hierarchies without
 * preview features.
 *
 * <ul>
 *   <li>An {@code instanceof} if/else chain (final since Java 16) classifies every
 *       {@link Command} and {@link JournalEvent} variant exhaustively — no {@code
 *       default} branch, no {@code switch} over sealed types.</li>
 *   <li>{@link Class#getPermittedSubclasses()} reflection asserts the permitted set
 *       of each sealed interface exactly equals the explicit expected list of nested
 *       records. This is the guard against someone adding a variant without updating
 *       handlers.</li>
 * </ul>
 *
 * <p>Compiles and runs on plain Java 17 with no preview flags.
 */
class CommandJournalEventSealingTest {

    private static final List<Command> ALL_COMMANDS = List.of(
        new Command.LoadPreset("braess"),
        new Command.LoadMap(new RoadGraph("m1", "map", "attr", List.of(), List.of(),
            List.of(), 4000, 4.0, new Bounds(0, 0, 100, 100))),
        new Command.AddRoad("a", "b", 2, 70.0, new LatencySpec.Linear(380.0)),
        new Command.RemoveRoad("e1"),
        new Command.ReopenRoad("e1"),
        new Command.Undo(),
        new Command.SetDemand(4000.0),
        new Command.SetTheta(4.0),
        new Command.SetTimeScale(1.0),
        new Command.SetRunMode(RunMode.LIVE),
        new Command.SetSignalMode(SignalMode.FIXED_TIME),
        new Command.Pause(),
        new Command.Resume(),
        new Command.Step()
    );

    private static final List<JournalEvent> ALL_EVENTS = List.of(
        new JournalEvent.TxnAbort(0L, 0.0),
        new JournalEvent.Reroute(0L, 0.0, 1, "n1"),
        new JournalEvent.GraphVersionBump(0L, 0.0, 1L),
        new JournalEvent.RoadClosing(0L, 0.0, "e1", 0),
        new JournalEvent.RoadRemoved(0L, 0.0, "e1"),
        new JournalEvent.RoadAdded(0L, 0.0, "e1"),
        new JournalEvent.CarParked(0L, 0.0, 1, "n1"),
        new JournalEvent.CarResumed(0L, 0.0, 1, "n1"),
        new JournalEvent.ShockwaveStarted(0L, 0.0, 0.0, 0.0, "e1", Map.of(), 0, 1.0, 0)
    );

    private static String classifyCommand(Command cmd) {
        if (cmd instanceof Command.LoadPreset) return "loadPreset";
        if (cmd instanceof Command.LoadMap) return "loadMap";
        if (cmd instanceof Command.AddRoad) return "addRoad";
        if (cmd instanceof Command.RemoveRoad) return "removeRoad";
        if (cmd instanceof Command.ReopenRoad) return "reopenRoad";
        if (cmd instanceof Command.Undo) return "undo";
        if (cmd instanceof Command.SetDemand) return "setDemand";
        if (cmd instanceof Command.SetTheta) return "setTheta";
        if (cmd instanceof Command.SetTimeScale) return "setTimeScale";
        if (cmd instanceof Command.SetRunMode) return "setRunMode";
        if (cmd instanceof Command.SetSignalMode) return "setSignalMode";
        if (cmd instanceof Command.Pause) return "pause";
        if (cmd instanceof Command.Resume) return "resume";
        if (cmd instanceof Command.Step) return "step";
        return null;
    }

    private static String classifyEvent(JournalEvent ev) {
        if (ev instanceof JournalEvent.TxnAbort) return "txnAbort";
        if (ev instanceof JournalEvent.Reroute) return "reroute";
        if (ev instanceof JournalEvent.GraphVersionBump) return "graphVersionBump";
        if (ev instanceof JournalEvent.RoadClosing) return "roadClosing";
        if (ev instanceof JournalEvent.RoadRemoved) return "roadRemoved";
        if (ev instanceof JournalEvent.RoadAdded) return "roadAdded";
        if (ev instanceof JournalEvent.CarParked) return "carParked";
        if (ev instanceof JournalEvent.CarResumed) return "carResumed";
        if (ev instanceof JournalEvent.ShockwaveStarted) return "shockwaveStarted";
        return null;
    }

    @Test
    void commandInstanceofChainCoversEveryVariant() {
        for (Command cmd : ALL_COMMANDS) {
            String kind = classifyCommand(cmd);
            assertNotNull(kind, "unhandled Command variant: " + cmd.getClass().getSimpleName());
        }
    }

    @Test
    void journalEventInstanceofChainCoversEveryVariant() {
        for (JournalEvent ev : ALL_EVENTS) {
            String kind = classifyEvent(ev);
            assertNotNull(kind, "unhandled JournalEvent variant: " + ev.getClass().getSimpleName());
        }
    }

    @Test
    void commandPermittedSubclassesMatchExpectedSet() {
        Set<Class<?>> permitted =
            Arrays.stream(Command.class.getPermittedSubclasses()).collect(Collectors.toSet());
        Set<Class<?>> expected = Set.of(
            Command.LoadPreset.class,
            Command.LoadMap.class,
            Command.AddRoad.class,
            Command.RemoveRoad.class,
            Command.ReopenRoad.class,
            Command.Undo.class,
            Command.SetDemand.class,
            Command.SetTheta.class,
            Command.SetTimeScale.class,
            Command.SetRunMode.class,
            Command.SetSignalMode.class,
            Command.Pause.class,
            Command.Resume.class,
            Command.Step.class
        );
        assertEquals(14, expected.size(), "Command must have exactly 14 nested record variants");
        assertEquals(expected, permitted,
            "Command.permittedSubclasses must equal the explicit expected set");
    }

    @Test
    void journalEventPermittedSubclassesMatchExpectedSet() {
        Set<Class<?>> permitted =
            Arrays.stream(JournalEvent.class.getPermittedSubclasses()).collect(Collectors.toSet());
        Set<Class<?>> expected = Set.of(
            JournalEvent.TxnAbort.class,
            JournalEvent.Reroute.class,
            JournalEvent.GraphVersionBump.class,
            JournalEvent.RoadClosing.class,
            JournalEvent.RoadRemoved.class,
            JournalEvent.RoadAdded.class,
            JournalEvent.CarParked.class,
            JournalEvent.CarResumed.class,
            JournalEvent.ShockwaveStarted.class
        );
        assertEquals(9, expected.size(), "JournalEvent must have exactly 9 nested record variants");
        assertEquals(expected, permitted,
            "JournalEvent.permittedSubclasses must equal the explicit expected set");
    }
}
