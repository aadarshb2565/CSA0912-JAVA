package com.flowcity.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Tests for LOD crossfade smoothstep weights.
 *
 * <p>Verifies that the four LOD blend weights always sum to 1.0 across the
 * full zoom range, and that smoothstep interpolation is monotonic.
 */
class LodCrossfadeTest {

    private static final float[] LOD_STOPS = {0.02f, 0.10f, 0.32f, 1.20f};

    /** Smoothstep: 3t^2 - 2t^3, mirrored for [0,1] domain. */
    private static float smoothstep(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    /** Compute LOD blend weights for a given zoom (px/m). */
    private static float[] lodWeights(float zoomPxPerMeter) {
        float[] w = new float[4];
        int level;
        if (zoomPxPerMeter < LOD_STOPS[0]) level = 0;
        else if (zoomPxPerMeter < LOD_STOPS[1]) level = 1;
        else if (zoomPxPerMeter < LOD_STOPS[2]) level = 2;
        else level = 3;

        if (level == 0) {
            float cross = lodCrossfade(zoomPxPerMeter, 0);
            w[0] = 1f - cross;
            w[1] = cross;
        } else if (level == 1) {
            float cross = lodCrossfade(zoomPxPerMeter, 1);
            w[1] = 1f - cross;
            w[2] = cross;
        } else if (level == 2) {
            float cross = lodCrossfade(zoomPxPerMeter, 2);
            w[2] = 1f - cross;
            w[3] = cross;
        } else {
            w[3] = 1f;
        }
        return w;
    }

    private static float lodCrossfade(float zoom, int level) {
        float a = LOD_STOPS[level];
        float b = LOD_STOPS[level + 1];
        if (zoom <= a) return 0f;
        if (zoom >= b) return 1f;
        return smoothstep((zoom - a) / (b - a));
    }

    @Test
    void weightsSumToOneAtAllZoomLevels() {
        // Test across the full zoom range, densely sampled
        for (float z = 0.001f; z <= 2.0f; z *= 1.01f) {
            float[] w = lodWeights(z);
            float sum = w[0] + w[1] + w[2] + w[3];
            assertEquals(1.0f, sum, 1e-4f,
                "LOD weights must sum to 1.0 at zoom=" + z);
        }

        // Also test exact boundary values
        for (float stop : LOD_STOPS) {
            float[] w = lodWeights(stop);
            float sum = w[0] + w[1] + w[2] + w[3];
            assertEquals(1.0f, sum, 1e-4f,
                "LOD weights must sum to 1.0 at stop=" + stop);
        }

        // Test below min and above max
        assertEquals(1.0f, lodWeights(0.001f)[0] + lodWeights(0.001f)[1]
            + lodWeights(0.001f)[2] + lodWeights(0.001f)[3], 1e-4f);
        assertEquals(1.0f, lodWeights(10.0f)[0] + lodWeights(10.0f)[1]
            + lodWeights(10.0f)[2] + lodWeights(10.0f)[3], 1e-4f);
    }

    @Test
    void weightsAreNonNegative() {
        for (float z = 0.001f; z <= 10.0f; z *= 1.05f) {
            float[] w = lodWeights(z);
            assertTrue(w[0] >= 0f, "w[0] >= 0 at " + z);
            assertTrue(w[1] >= 0f, "w[1] >= 0 at " + z);
            assertTrue(w[2] >= 0f, "w[2] >= 0 at " + z);
            assertTrue(w[3] >= 0f, "w[3] >= 0 at " + z);
        }
    }

    @Test
    void onlyAdjacentLodsHaveNonZeroWeights() {
        // At any zoom, at most two adjacent LOD levels should have non-zero weight
        for (float z = 0.001f; z <= 10.0f; z *= 1.02f) {
            float[] w = lodWeights(z);
            int nonZero = 0;
            for (float wi : w) {
                if (wi > 1e-6f) nonZero++;
            }
            assertTrue(nonZero <= 2,
                "At most 2 adjacent LODs non-zero at " + z + ", got " + nonZero);
        }
    }

    @Test
    void smoothstepIsMonotonic() {
        float prev = -1f;
        for (float t = 0f; t <= 1f; t += 0.01f) {
            float val = smoothstep(t);
            assertTrue(val >= prev - 1e-6f, "smoothstep must be monotonic");
            prev = val;
        }
        assertEquals(0f, smoothstep(0f), 1e-6f);
        assertEquals(1f, smoothstep(1f), 1e-6f);
        assertEquals(0.5f, smoothstep(0.5f), 1e-6f);
    }
}
