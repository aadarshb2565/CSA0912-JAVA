package com.flowcity.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.flowcity.contract.RoadGraph;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Route cache invalidation on graph version change.
 */
class RouteCacheInvalidationTest {

    @Test
    void cacheInvalidatedOnVersionBump() {
        RouteCache cache = new RouteCache();
        List<List<String>> routes = List.of(
            List.of("e1", "e2"),
            List.of("e3", "e4")
        );

        cache.put("S", "T", 1, null, routes);
        assertEquals(routes, cache.get("S", "T", 1, null));

        // Version bumps -> cache is empty
        cache.invalidateOnVersionChange(2);
        assertNull(cache.get("S", "T", 1, null));
        assertNull(cache.get("S", "T", 2, null));
    }
}
