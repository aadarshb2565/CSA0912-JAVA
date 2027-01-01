package com.flowcity.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Tests for {@link FlowCityScreen#fitZoom(float, float, float, float)}. */
class FlowCityFitZoomTest {

    @Test
    void fitZoomCoversEntireGraph() {
        float gw = 8300f;
        float gh = 3900f;
        float vw = 1920f;
        float vh = 1080f;
        float z = FlowCityScreen.fitZoom(gw, gh, vw, vh);

        // fitZoom must be > 1 (needs to zoom out to fit)
        assertTrue(z > 1f, "fitZoom should be > 1 for large graph, got " + z);

        // When zoomed by z, the entire graph width must fit in the viewport
        assertTrue(vw * z >= gw, "Graph width should fit: vw*z=" + (vw * z) + " gw=" + gw);
    }

    @Test
    void fitZoomSmallGraphLessThanOne() {
        float gw = 100f;
        float gh = 100f;
        float vw = 1920f;
        float vh = 1080f;
        float z = FlowCityScreen.fitZoom(gw, gh, vw, vh);

        // Small graph should need zoom < 1 (zoom in)
        assertTrue(z < 1f, "fitZoom should be < 1 for small graph, got " + z);
    }
}
