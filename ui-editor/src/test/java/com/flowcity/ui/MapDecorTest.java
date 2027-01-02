package com.flowcity.ui;

import com.flowcity.contract.RoadGraph;
import com.flowcity.headless.RoadGraphLoader;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MapDecorTest {

    @Test void proceduralDecorIsNonEmptyAndDeterministic() {
        RoadGraph g = new RoadGraphLoader().load("braess");
        MapDecor.Decor a = MapDecor.forMap(g);
        MapDecor.Decor b = MapDecor.forMap(g);
        assertTrue(a.blocks.length > 0, "procedural decor must produce city blocks");
        assertEquals(a.blocks.length, b.blocks.length);
        assertArrayEquals(a.blocks[0], b.blocks[0], 1e-6f);
        assertEquals(a.park.length, b.park.length);
    }

    @Test void demoMapsKeepHandAuthoredDecor() {
        MapDecor.Decor grid = MapDecor.forMap(SyntheticMaps.gridCity());
        assertTrue(grid.water.length > 0, "grid city must keep its river");
        assertTrue(grid.blocks.length > 0);
        MapDecor.Decor ring = MapDecor.forMap(SyntheticMaps.ringCity());
        assertTrue(ring.parkCircles.length > 0, "ring city must keep its central park");
        MapDecor.Decor bend = MapDecor.forMap(SyntheticMaps.riverBend());
        assertTrue(bend.water.length > 0, "river bend must keep its river");
    }
}
