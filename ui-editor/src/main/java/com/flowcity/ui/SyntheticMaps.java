package com.flowcity.ui;

import com.flowcity.contract.*;

import java.util.ArrayList;
import java.util.List;

/** Deterministic curved demo networks built directly as immutable RoadGraphs. */
public final class SyntheticMaps {
    private SyntheticMaps() { }

    private static final class B {
        final List<Node> nodes = new ArrayList<>();
        final List<Edge> edges = new ArrayList<>();
        Node n(String id, double x, double y, String name, boolean sig) {
            Node n = new Node(id, x, y, name, 60, sig); nodes.add(n); return n;
        }
        void e(String id, String a, String b, String name, int lanes, double kph, List<Point> pts, LatencySpec spec) {
            double len = 0;
            for (int i = 1; i < pts.size(); i++) len += Math.hypot(pts.get(i).x() - pts.get(i - 1).x(), pts.get(i).y() - pts.get(i - 1).y());
            edges.add(new Edge(id, a, b, name, List.copyOf(pts), len, lanes, kph, spec, EdgeState.OPEN));
        }
        void two(String id, String a, String b, String name, int lanes, double kph, List<Point> pts, LatencySpec spec) {
            e(id, a, b, name, lanes, kph, pts, spec);
            List<Point> rev = new ArrayList<>(pts); java.util.Collections.reverse(rev);
            e(id + "r", b, a, name + " (rev)", lanes, kph, rev, spec);
        }
        RoadGraph build(String id, String name, List<OdPair> ods, double demand) {
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (Node n : nodes) { minX = Math.min(minX, n.x()); maxX = Math.max(maxX, n.x()); minY = Math.min(minY, n.y()); maxY = Math.max(maxY, n.y()); }
            for (Edge e : edges) for (Point p : e.polyline()) { minX = Math.min(minX, p.x()); maxX = Math.max(maxX, p.x()); minY = Math.min(minY, p.y()); maxY = Math.max(maxY, p.y()); }
            return new RoadGraph(id, name, "Synthetic demo network", List.copyOf(nodes), List.copyOf(edges),
                List.copyOf(ods), demand, 4.0, new Bounds(minX - 200, minY - 200, maxX + 200, maxY + 200));
        }
    }

    private static LatencySpec bpr(List<Point> pts, double kph, int lanes) {
        double len = 0;
        for (int i = 1; i < pts.size(); i++) len += Math.hypot(pts.get(i).x() - pts.get(i - 1).x(), pts.get(i).y() - pts.get(i - 1).y());
        return new LatencySpec.Bpr(Math.max(0.2, len / (kph / 3.6) / 60.0), lanes * 1800);
    }

    private static List<Point> line(double x1, double y1, double x2, double y2) {
        return List.of(new Point(x1, y1), new Point(x2, y2));
    }

    /** Dense 7x5 grid, curved diagonal avenue and sine-curved riverfront boulevard. */
    public static RoadGraph gridCity() {
        B b = new B();
        int cols = 7, rows = 5; double sp = 450;
        for (int r = 0; r < rows; r++) for (int q = 0; q < cols; q++)
            b.n("N" + q + "_" + r, q * sp, r * sp, "Jct " + q + "-" + r, (q % 2 == 0) && (r % 2 == 0));
        for (int r = 0; r < rows; r++) for (int q = 0; q < cols - 1; q++) {
            List<Point> p = line(q * sp, r * sp, (q + 1) * sp, r * sp);
            int lanes = r % 2 == 0 ? 2 : 1; double kph = r % 2 == 0 ? 50 : 30;
            b.two("H" + q + "_" + r, "N" + q + "_" + r, "N" + (q + 1) + "_" + r, "Street " + r, lanes, kph, p, bpr(p, kph, lanes));
        }
        for (int q = 0; q < cols; q++) for (int r = 0; r < rows - 1; r++) {
            List<Point> p = line(q * sp, r * sp, q * sp, (r + 1) * sp);
            int lanes = q % 2 == 0 ? 2 : 1; double kph = q % 2 == 0 ? 50 : 30;
            b.two("V" + q + "_" + r, "N" + q + "_" + r, "N" + q + "_" + (r + 1), "Avenue " + q, lanes, kph, p, bpr(p, kph, lanes));
        }
        List<Point> diag = FlowCityScreen.chaikin(List.of(
            new Point(0, 0), new Point(900, 700), new Point(1800, 1100), new Point(2700, 1800)), 2);
        b.two("DIAG", "N0_0", "N6_4", "Broadway", 2, 60, diag, bpr(diag, 60, 2));
        List<Point> raw = new ArrayList<>();
        for (int i = 0; i <= 12; i++) raw.add(new Point(i * 225, -260 + Math.sin(i * 0.55) * 90));
        List<Point> boul = FlowCityScreen.chaikin(raw, 1);
        b.n("BW", 0, -260, "West Quay", false); b.n("BE", 2700, boul.get(boul.size() - 1).y(), "East Quay", false);
        b.two("BOUL", "BW", "BE", "Riverfront Blvd", 2, 50, boul, bpr(boul, 50, 2));
        b.two("BWL", "BW", "N0_0", "Quay Link W", 1, 30, line(0, -260, 0, 0), bpr(line(0, -260, 0, 0), 30, 1));
        b.two("BEL", "BE", "N6_0", "Quay Link E", 1, 30, line(2700, boul.get(boul.size() - 1).y(), 2700, 0), bpr(line(2700, -300, 2700, 0), 30, 1));
        return b.build("grid", "Grid City", List.of(
            new OdPair("N0_4", "N6_0", 0.45), new OdPair("N6_0", "N0_4", 0.30), new OdPair("BW", "BE", 0.25)), 4200);
    }

    /** Smoothed outer + inner ring roads with radial spokes and a central hub. */
    public static RoadGraph ringCity() {
        B b = new B();
        int outer = 16, inner = 8; double ro = 1400, ri = 700;
        List<Point> oPts = new ArrayList<>(), iPts = new ArrayList<>();
        for (int i = 0; i < outer; i++) { double a = i * Math.PI * 2 / outer; oPts.add(new Point(Math.cos(a) * ro, Math.sin(a) * ro)); }
        for (int i = 0; i < inner; i++) { double a = i * Math.PI * 2 / inner; iPts.add(new Point(Math.cos(a) * ri, Math.sin(a) * ri)); }
        for (int i = 0; i < outer; i++) b.n("O" + i, oPts.get(i).x(), oPts.get(i).y(), "Outer " + i, i % 4 == 0);
        for (int i = 0; i < inner; i++) b.n("I" + i, iPts.get(i).x(), iPts.get(i).y(), "Inner " + i, true);
        b.n("HUB", 0, 0, "Central Hub", true);
        List<Point> oSmooth = FlowCityScreen.chaikin(closed(oPts), 2);
        List<Point> iSmooth = FlowCityScreen.chaikin(closed(iPts), 2);
        for (int i = 0; i < outer; i++) {
            List<Point> seg = slice(oSmooth, i, outer);
            b.two("OR" + i, "O" + i, "O" + ((i + 1) % outer), "Ring Rd", 2, 70, seg, bpr(seg, 70, 2));
        }
        for (int i = 0; i < inner; i++) {
            List<Point> seg = slice(iSmooth, i, inner);
            b.two("IR" + i, "I" + i, "I" + ((i + 1) % inner), "Inner Ring", 1, 40, seg, bpr(seg, 40, 1));
            List<Point> sp = line(iPts.get(i).x(), iPts.get(i).y(), oPts.get(i * 2).x(), oPts.get(i * 2).y());
            b.two("SP" + i, "I" + i, "O" + (i * 2), "Spoke " + i, 2, 50, sp, bpr(sp, 50, 2));
            List<Point> hp = line(0, 0, iPts.get(i).x(), iPts.get(i).y());
            b.two("HS" + i, "HUB", "I" + i, "Hub Ave " + i, 2, 50, hp, bpr(hp, 50, 2));
        }
        return b.build("ring", "Ring City", List.of(
            new OdPair("HUB", "O0", 0.35), new OdPair("O8", "HUB", 0.35), new OdPair("O4", "O12", 0.30)), 3800);
    }

    /**
     * Curved playable Braess network: 22 directed edges.
     * Latency mirrors the classic paradox: SV/WT Linear(250), SW/VT Constant(18),
     * bridge VW Constant(0.5). With-bridge route cost 2f/250+0.5 vs split f/250+18.
     * A curved local loop (P, R) adds texture without touching the paradox core.
     */
    public static RoadGraph riverBend() {
        B b = new B();
        b.n("W", 0, 900, "Westbank", false);
        b.n("E", 3200, 900, "Eastport", false);
        b.n("V", 1400, 300, "North Jct", true);
        b.n("Wn", 1400, 1500, "South Jct", true);
        b.n("Q", 2600, 900, "Rivergate", true);
        b.n("P", 700, 150, "North Quay", false);
        b.n("R", 700, 1650, "South Quay", false);

        List<Point> nRamp = FlowCityScreen.chaikin(List.of(new Point(0, 900), new Point(600, 500), new Point(1400, 300)), 2);
        List<Point> sRamp = FlowCityScreen.chaikin(List.of(new Point(0, 900), new Point(600, 1300), new Point(1400, 1500)), 2);
        List<Point> nArt = FlowCityScreen.chaikin(List.of(new Point(1400, 300), new Point(2000, 250), new Point(2600, 500), new Point(2600, 900)), 2);
        List<Point> sArt = FlowCityScreen.chaikin(List.of(new Point(1400, 1500), new Point(2000, 1550), new Point(2600, 1300), new Point(2600, 900)), 2);
        List<Point> bridge = List.of(new Point(1400, 300), new Point(1400, 1500));
        List<Point> east = line(2600, 900, 3200, 900);
        List<Point> retN = FlowCityScreen.chaikin(List.of(new Point(3200, 900), new Point(2600, 400), new Point(2000, 200), new Point(1400, 300)), 2);
        List<Point> retS = FlowCityScreen.chaikin(List.of(new Point(3200, 900), new Point(2600, 1400), new Point(2000, 1600), new Point(1400, 1500)), 2);

        b.e("SV", "W", "V", "North Ramp", 2, 70, nRamp, new LatencySpec.Linear(250));
        b.e("VS", "V", "W", "North Ramp (rev)", 2, 70, rev(nRamp), new LatencySpec.Linear(250));
        b.e("SW", "W", "Wn", "South Arterial", 3, 50, sRamp, new LatencySpec.Constant(18));
        b.e("WS", "Wn", "W", "South Arterial (rev)", 3, 50, rev(sRamp), new LatencySpec.Constant(18));
        b.e("VT", "V", "Q", "North Arterial", 3, 50, nArt, new LatencySpec.Constant(18));
        b.e("TV", "Q", "V", "North Arterial (rev)", 3, 50, rev(nArt), new LatencySpec.Constant(18));
        b.e("WT", "Wn", "Q", "South Ramp", 2, 70, sArt, new LatencySpec.Linear(250));
        b.e("TW", "Q", "Wn", "South Ramp (rev)", 2, 70, rev(sArt), new LatencySpec.Linear(250));
        b.e("VW", "V", "Wn", "Midspan Bridge", 2, 90, bridge, new LatencySpec.Constant(0.5));
        b.e("WV", "Wn", "V", "Midspan Bridge (rev)", 2, 90, rev(bridge), new LatencySpec.Constant(0.5));
        b.e("QE", "Q", "E", "East Approach", 3, 60, east, bpr(east, 60, 3));
        b.e("EQ", "E", "Q", "East Approach (rev)", 3, 60, rev(east), bpr(east, 60, 3));
        b.e("EV", "E", "V", "Return North", 2, 60, retN, new LatencySpec.Linear(300));
        b.e("EW", "E", "Wn", "Return South", 2, 60, retS, new LatencySpec.Linear(300));

        List<Point> wp = FlowCityScreen.chaikin(List.of(new Point(0, 900), new Point(300, 400), new Point(700, 150)), 2);
        List<Point> pv = FlowCityScreen.chaikin(List.of(new Point(700, 150), new Point(1050, 180), new Point(1400, 300)), 2);
        List<Point> wr = FlowCityScreen.chaikin(List.of(new Point(0, 900), new Point(300, 1400), new Point(700, 1650)), 2);
        List<Point> rw = FlowCityScreen.chaikin(List.of(new Point(700, 1650), new Point(1050, 1620), new Point(1400, 1500)), 2);
        b.two("WP", "W", "P", "Quay Rd N", 1, 30, wp, bpr(wp, 30, 1));
        b.two("PV", "P", "V", "Quay Link N", 1, 30, pv, bpr(pv, 30, 1));
        b.two("WR", "W", "R", "Quay Rd S", 1, 30, wr, bpr(wr, 30, 1));
        b.two("RW", "R", "Wn", "Quay Link S", 1, 30, rw, bpr(rw, 30, 1));

        return b.build("bend", "River Bend", List.of(new OdPair("W", "E", 0.6), new OdPair("E", "W", 0.4)), 4000);
    }

    private static List<Point> closed(List<Point> p) {
        List<Point> out = new ArrayList<>(p); out.add(p.get(0)); return out;
    }

    private static List<Point> slice(List<Point> smooth, int i, int n) {
        int per = (smooth.size() - 1) / n;
        List<Point> out = new ArrayList<>();
        int a = i * per, b2 = Math.min(smooth.size() - 1, (i + 1) * per);
        out.add(smooth.get(a));
        for (int k = a + 1; k < b2; k++) out.add(smooth.get(k));
        out.add(smooth.get(b2));
        return out;
    }

    private static List<Point> rev(List<Point> p) {
        List<Point> out = new ArrayList<>(p); java.util.Collections.reverse(out); return out;
    }
}
