package com.flowcity.ui;

import com.badlogic.gdx.math.EarClippingTriangulator;
import com.badlogic.gdx.utils.ShortArray;

import java.util.ArrayList;
import java.util.List;

/**
 * Static cartographic context per map: water, parks and city blocks, drawn beneath the
 * road layer so the scene reads as a map rather than a graph diagram. Built once per
 * map change; triangles are precomputed (no per-frame triangulation).
 */
public final class MapDecor {
    private MapDecor() { }

    public static final class Decor {
        public static final Decor EMPTY = new Decor(new float[0], new float[0], new float[0][], new float[0][], new float[0][]);
        public final float[] water;      // triangle soup, 6 floats per tri
        public final float[] park;       // triangle soup
        public final float[][] waterCircles; // x,y,r
        public final float[][] parkCircles;  // x,y,r
        public final float[][] blocks;   // x,y,w,h axis-aligned
        Decor(float[] water, float[] park, float[][] waterCircles, float[][] parkCircles, float[][] blocks) {
            this.water = water; this.park = park; this.waterCircles = waterCircles;
            this.parkCircles = parkCircles; this.blocks = blocks;
        }
    }

    public static Decor forMap(String mapId) {
        switch (mapId == null ? "" : mapId) {
            case "grid": return grid();
            case "ring": return ring();
            case "bend": return bend();
            default: return Decor.EMPTY;
        }
    }

    private static float[] tris(List<Float> poly) {
        float[] v = new float[poly.size()];
        for (int i = 0; i < v.length; i++) v[i] = poly.get(i);
        ShortArray idx = new EarClippingTriangulator().computeTriangles(v);
        float[] out = new float[idx.size * 2];
        for (int i = 0; i < idx.size; i++) {
            out[i * 2] = v[idx.items[i] * 2];
            out[i * 2 + 1] = v[idx.items[i] * 2 + 1];
        }
        return out;
    }

    private static List<Float> poly() { return new ArrayList<>(); }

    private static void pt(List<Float> p, double x, double y) { p.add((float) x); p.add((float) y); }

    /** River south of the Riverfront Blvd, following its sine curve. */
    private static Decor grid() {
        List<Float> w = poly();
        int n = 26;
        for (int i = 0; i <= n; i++) {
            double x = -150 + i * (3000.0 / n);
            pt(w, x, -380 + Math.sin((x / 225.0) * 0.55) * 90);
        }
        for (int i = n; i >= 0; i--) {
            double x = -150 + i * (3000.0 / n);
            pt(w, x, -700 + Math.sin((x / 225.0) * 0.55) * 90);
        }
        List<float[]> blocks = new ArrayList<>();
        float sp = 450f, inset = 48f;
        for (int q = 0; q < 6; q++) for (int r = 0; r < 4; r++) {
            if (q == 2 && r == 2) continue; // park cell
            blocks.add(new float[] { q * sp + inset, r * sp + inset, sp - 2 * inset, sp - 2 * inset });
        }
        List<Float> park = poly();
        pt(park, 2 * sp + inset, 2 * sp + inset); pt(park, 3 * sp - inset, 2 * sp + inset);
        pt(park, 3 * sp - inset, 3 * sp - inset); pt(park, 2 * sp + inset, 3 * sp - inset);
        return new Decor(tris(w), tris(park), new float[0][], new float[0][], blocks.toArray(new float[0][]));
    }

    /** Central park inside the inner ring, with a pond. */
    private static Decor ring() {
        return new Decor(new float[0], new float[0],
            new float[][] { { 260f, -190f, 150f } },
            new float[][] { { 0f, 0f, 560f } },
            new float[0][]);
    }

    /** Horizontal river crossed by the Midspan Bridge. */
    private static Decor bend() {
        List<Float> w = poly();
        int n = 20;
        for (int i = 0; i <= n; i++) {
            double x = 950 + i * (1100.0 / n);
            pt(w, x, 1020 + Math.sin(x * 0.004) * 25);
        }
        for (int i = n; i >= 0; i--) {
            double x = 950 + i * (1100.0 / n);
            pt(w, x, 780 + Math.sin(x * 0.004) * 25);
        }
        return new Decor(tris(w), new float[0], new float[0][], new float[0][], new float[0][]);
    }
}
