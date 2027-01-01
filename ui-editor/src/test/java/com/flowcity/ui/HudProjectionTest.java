package com.flowcity.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link FlowCityScreen#fitZoom(float, float, float, float)}
 * produces zoom values that correctly fit graph bounds within the viewport.
 * This tests the projection logic used by {@link FlowCityScreen#drawHud}.
 */
class HudProjectionTest {

    @Test
    void fitZoomFitsRiversideBoundsInViewport() {
        // Riverside world bounds are approximately 7800 x 3640
        float gw = 7800f;
        float gh = 3640f;
        float vw = 1920f;
        float vh = 1080f;
        float z = FlowCityScreen.fitZoom(gw, gh, vw, vh);

        // zoom should be > 1 (need to zoom out to fit large map)
        assertTrue(z > 1f, "fitZoom should be > 1 for large graph, got " + z);

        // When zoomed by z, the entire graph width and height should fit in viewport
        assertTrue(vw * z >= gw, "Graph width should fit: vw*z=" + (vw * z) + " gw=" + gw);
        assertTrue(vh * z >= gh, "Graph height should fit: vh*z=" + (vh * z) + " gh=" + gh);
    }

    @Test
    void fitZoomSmallGraphLessThanOne() {
        float gw = 100f;
        float gh = 100f;
        float vw = 1920f;
        float vh = 1080f;
        float z = FlowCityScreen.fitZoom(gw, gh, vw, vh);

        assertTrue(z < 1f, "fitZoom should be < 1 for small graph, got " + z);
    }
}
