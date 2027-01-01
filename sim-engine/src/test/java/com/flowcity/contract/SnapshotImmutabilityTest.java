package com.flowcity.contract;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Fast test: snapshot {@link List}/{@link Map} fields reject mutation.
 *
 * <p>The UI reads snapshots from another thread with no locking, so genuine deep
 * immutability is required: defensive copying in compact constructors must make
 * the collections unmodifiable.
 */
class SnapshotImmutabilityTest {

    @Test
    void worldSnapshotEdgeListRejectsMutation() {
        WorldSnapshot snap = new WorldSnapshot(
            0L, 0.0, 0L,
            List.of(new EdgeSnap("e1", EdgeState.OPEN, 0, 0, 0, 0, 0)),
            List.of(), List.of(), List.of(),
            new Metrics(0, 0, 0, false, 0, 0, 0, 0, 0, 0, false)
        );
        assertThrows(UnsupportedOperationException.class, () -> snap.edges().add(null));
        assertThrows(UnsupportedOperationException.class, () -> snap.edges().clear());
        assertThrows(UnsupportedOperationException.class, () -> snap.cars().add(null));
        assertThrows(UnsupportedOperationException.class, () -> snap.signals().clear());
        assertThrows(UnsupportedOperationException.class, () -> snap.parking().clear());
    }

    @Test
    void shockwaveStartedNodeHopsMapRejectsMutation() {
        JournalEvent.ShockwaveStarted ev = new JournalEvent.ShockwaveStarted(
            0L, 0.0, 0.0, 0.0, "e1", Map.of("n1", 1), 1, 1.0, 0
        );
        assertThrows(UnsupportedOperationException.class, () -> ev.nodeHops().put("n2", 2));
        assertThrows(UnsupportedOperationException.class, () -> ev.nodeHops().clear());
    }
}
