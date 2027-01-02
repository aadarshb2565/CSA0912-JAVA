package com.flowcity.ui;

import com.badlogic.gdx.math.EarClippingTriangulator;
import com.badlogic.gdx.utils.ShortArray;
import com.flowcity.contract.Edge;
import com.flowcity.contract.Point;
import com.flowcity.contract.RoadGraph;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Static cartographic context per map: water, parks and city blocks beneath the road
 * layer. Hand-authored for the synthetic demo maps; any other map (OSM imports,
 * presets) gets deterministic procedural city blocks inferred from road clearance,
 * so every map reads as a map rather than a graph diagram. Built once per map change.
 */
public final class MapDecor {
    private MapDecor() { }

    public static final class Decor {
        public static final Decor EMPTY = new Decor(new float[0], new float[0], new float[0][], new float[0][], new float[0][]);
        public final float[] water;          // triangle soup, 6 floats per tri
        public final float[] park;           // triangle soup
        public final float[][] waterCircles; // x,y,r
        public final float[][] parkCircles;  // x,y,r
        public final float[][] blocks;       // x,y,w,h axis-aligned
        Decor(float[] water, float[] park, float[][] waterCircles, float[][] parkCircles, float[][] blocks) {
            this.water = water; this.park = park; this.waterCircles = waterCircles;
            this.parkCircles = parkCircles; this.blocks = blocks;
        }
    }

    public static Decor forMap(RoadGraph g) {
        String id = g == null || g.mapId() == null ? "" : g.mapId();
        switch (id) {
            case "grid": return grid();
            case "ring": return ring();
            case "bend": return bend();
            default: return procedural(g);
        }
    }

    // ---------------- procedural fallback ----------------
    private static Decor procedural(RoadGraph g) {
        if (g == null || g.edges().isEmpty()) return Decor.EMPTY;
        var b = g.worldBounds();
        float cell = 150f, inset = 20f, clearance = 40f;
        List<float[]> blocks = new ArrayList<>();
        List<float[]> parks = new ArrayList<>();
        Random rnd = new Random(g.mapId().hashCode() * 31L + 7);
        for (float x = (float) b.minX() + 40; x + cell < b.maxX() && blocks.size() + parks.size() < 900; x += cell) {
            for (float y = (float) b.minY() + 40; y + cell < b.maxY() && blocks.size() + parks.size() < 900; y += cell) {
                float cx = x + cell / 2, cy = y + cell / 2;
                if (minRoadDist(g, cx, cy) < clearance) continue;
                float[] rect = { x + inset, y + inset, cell - 2 * inset, cell - 2 * inset };
                if (parks.size() < 40 && rnd.nextInt(100) < 7) parks.add(rect);
                else blocks.add(rect);
            }
        }
        // parks as triangle pairs so they render through the same soup path
        List<Float> parkPoly = new ArrayList<>();
        float[] parkTris = new float[parks.size() * 12];
        int i = 0;
        for (float[] r : parks) {
            float x0 = r[0], y0 = r[1], x1 = r[0] + r[2], y1 = r[1] + r[3];
            parkTris[i++] = x0; parkTris[i++] = y0; parkTris[i++] = x1; parkTris[i++] = y0; parkTris[i++] = x1; parkTris[i++] = y1;
            parkTris[i++] = x0; parkTris[i++] = y0; parkTris[i++] = x1; parkTris[i++] = y1; parkTris[i++] = x0; parkTris[i++] = y1;
        }
        return new Decor(new float[0], parkTris, new float[0][], new float[0][], blocks.toArray(new float[0][]));
    }

    private static double minRoadDist(RoadGraph g, float px, float py) {
        double best = Double.MAX_VALUE;
        for (Edge e : g.edges()) {
            List<Point> p = e.polyline();
            for (int i = 0; i < p.size() - 1; i++) {
                double d = segDist(px, py, p.get(i).x(), p.get(i).y(), p.get(i + 1).x(), p.get(i + 1).y());
                if (d < best) best = d;
                if (best < 4) return best;
            }
        }
        return best;
    }

    private static double segDist(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / l2));
        return Math.hypot(px - (ax + dx * t), py - (ay + dy * t));
    }

    // ---------------- hand-authored demo decor ----------------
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
            if (q == 2 && r == 2) continue;
            blocks.add(new float[] { q * sp + inset, r * sp + inset, sp - 2 * inset, sp - 2 * inset });
        }
        List<Float> park = poly();
        pt(park, 2 * sp + inset, 2 * sp + inset); pt(park, 3 * sp - inset, 2 * sp + inset);
        pt(park, 3 * sp - inset, 3 * sp - inset); pt(park, 2 * sp + inset, 3 * sp - inset);
        return new Decor(tris(w), tris(park), new float[0][], new float[0][], blocks.toArray(new float[0][]));
    }

    private static Decor ring() {
        return new Decor(new float[0], new float[0],
            new float[][] { { 260f, -190f, 150f } },
            new float[][] { { 0f, 0f, 560f } },
            new float[0][]);
    }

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
