package com.flowcity.ui;

import com.flowcity.contract.*;
import com.flowcity.sim.SimulationEngineImpl;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SyntheticMapsTest {

    private void checkMap(RoadGraph g) {
        assertTrue(g.nodes().size() >= 7, g.mapId() + " nodes");
        assertTrue(g.edges().size() >= 20, g.mapId() + " edges");
        assertFalse(g.odPairs().isEmpty());
        Set<String> ids = new HashSet<>();
        for (Node n : g.nodes()) ids.add(n.id());
        Map<String, List<String>> out = new HashMap<>();
        boolean curved = false;
        for (Edge e : g.edges()) {
            out.computeIfAbsent(e.from(), k -> new ArrayList<>()).add(e.to());
            if (e.polyline().size() > 2) curved = true;
        }
        assertTrue(curved, g.mapId() + " must contain curved polylines");
        for (OdPair od : g.odPairs()) {
            assertTrue(ids.contains(od.origin()) && ids.contains(od.dest()));
            Set<String> seen = new HashSet<>(); Deque<String> q = new ArrayDeque<>();
            q.add(od.origin()); seen.add(od.origin());
            while (!q.isEmpty()) { String u = q.poll(); for (String v : out.getOrDefault(u, List.of())) if (seen.add(v)) q.add(v); }
            assertTrue(seen.contains(od.dest()), g.mapId() + " OD unreachable: " + od.origin() + "->" + od.dest());
        }
        SimulationEngineImpl eng = new SimulationEngineImpl(g, RunMode.REFERENCE, SignalMode.FIXED_TIME, 7L);
        eng.start();
        eng.runTicks(900);
        assertTrue(eng.latest().metrics().activeCars() > 0, g.mapId() + " must spawn traffic");
        eng.stop();
    }

    @Test void gridCityWorks() { checkMap(SyntheticMaps.gridCity()); }
    @Test void ringCityWorks() { checkMap(SyntheticMaps.ringCity()); }
    @Test void riverBendWorks() { checkMap(SyntheticMaps.riverBend()); }
}
