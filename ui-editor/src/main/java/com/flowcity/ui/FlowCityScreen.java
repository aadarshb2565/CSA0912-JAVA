package com.flowcity.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.FitViewport;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.flowcity.contract.*;
import com.flowcity.headless.RoadGraphLoader;
import com.flowcity.osm.MapLoader;
import com.flowcity.sim.SimulationEngineImpl;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * FlowCity screen.
 * Invariants: roads always drawn from engine.currentGraph(); graph ref refreshed by
 * identity (race-free); HUD in its own 1920x1080 viewport; mouse drag pans by screen
 * delta only; wheel changes zoom scalar only.
 */
public class FlowCityScreen extends InputAdapter implements Screen {

    // ---------- palettes ----------
    private static final Color[][] PALETTES = {
        { c(0x070a10ff), c(0x3a4a5cff), c(0x1b2430ff), c(0xc8d4e0ff), c(0xa3e635ff), c(0xf59e0bff), c(0xff3b5cff), c(0x22d3eeff), c(0xd946efff), c(0x3b82f6ff), c(0x0f1620f2), c(0xe9e3d7ff), c(0x8ea4baff) },
        { c(0x040a12ff), c(0x2a5f80ff), c(0x0d2436ff), c(0xa9d8f2ff), c(0x7dffb2ff), c(0xffc247ff), c(0xff5f7aff), c(0x38e1ffff), c(0xc084fcff), c(0x60a5faff), c(0x0a1a2af2), c(0xdff2ffff), c(0x84b6d6ff) },
        { c(0x0d0710ff), c(0x54356aff), c(0x241631ff), c(0xe5cdf0ff), c(0xc6f542ff), c(0xffb020ff), c(0xff2d55ff), c(0x6ee7ffff), c(0xff4fd8ff), c(0x7c9cffff), c(0x1b1022f2), c(0xf6e9f2ff), c(0xc39ec4ff) }
    };
    private static final String[] PALETTE_NAMES = { "Night Aerial", "Blueprint", "Thermal" };
    private int palIdx = 0;
    private Color bg() { return PALETTES[palIdx][0]; }
    private Color curb() { return PALETTES[palIdx][1]; }
    private Color asphalt() { return PALETTES[palIdx][2]; }
    private Color dash() { return PALETTES[palIdx][3]; }
    private Color free() { return PALETTES[palIdx][4]; }
    private Color busy() { return PALETTES[palIdx][5]; }
    private Color jam() { return PALETTES[palIdx][6]; }
    private Color accent() { return PALETTES[palIdx][7]; }
    private Color shock() { return PALETTES[palIdx][8]; }
    private Color parkedC() { return PALETTES[palIdx][9]; }
    private Color panel() { return PALETTES[palIdx][10]; }
    private Color text() { return PALETTES[palIdx][11]; }
    private Color dim() { return PALETTES[palIdx][12]; }
    private static Color c(int rgba) { return new Color(rgba); }

    private static final float LANE_W = 3.3f;
    private static final float[] LOD_STOPS = { 0.02f, 0.10f, 0.32f, 1.20f };
    private static final double DT = 1.0 / 30.0;
    private static final float MIN_ZOOM = 0.02f, MAX_ZOOM = 50f;
    private static final float RAIL_W = 300f, TOP_H = 46f, BOT_H = 28f;

    // ---------- engine / world ----------
    private final SimulationEngineImpl engine;
    private RoadGraph graph;
    private String mapSource = "braess";
    private final Map<String, EdgeData> edges = new HashMap<>();
    private final Map<String, Node> nodes = new HashMap<>();
    private final Map<String, Float> nodeRadius = new HashMap<>();
    private final List<Shock> shocks = new ArrayList<>();
    private long lastJournalTick = 0;
    private String ticker = "";
    private double tickAccumulator = 0;
    private String drawNodeA = null;
    private String inspectId = null;
    private int inspectKind = 0; // 0 none, 1 edge, 2 car, 3 node
    private String toast = "";
    private long toastUntilMs = 0;
    private boolean exportPngRequested = false;
    private String tool = "SELECT";
    private volatile boolean fetching = false;
    private final Vector2 mouseScreen = new Vector2(-1, -1);
    private final Vector2 lastPan = new Vector2();
    private boolean panning = false;

    // visual controls
    private float roadW = 1.0f, carScale = 1.0f, heat = 0.6f;
    private boolean marks = true, labels = true, grid = false, heads = true;
    private int lodMode = 0; // 0 auto, 1..4 forced

    private static final class EdgeData {
        final Edge edge; final boolean dual; final float bodyW;
        final float[] xs, ys, cum; final float len;
        EdgeData(Edge e, boolean dual, float rw) {
            edge = e; this.dual = dual;
            bodyW = e.lanes() * LANE_W * rw;
            float off = dual ? bodyW / 2f + 1.2f : 0f;
            float[][] p = offsetPoly(e.polyline(), off);
            xs = p[0]; ys = p[1];
            cum = new float[xs.length];
            for (int i = 1; i < xs.length; i++)
                cum[i] = cum[i - 1] + (float) Math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]);
            len = Math.max(1f, cum[cum.length - 1]);
        }
    }

    private static final class Shock {
        final float x, y, avg; final double t0; final Map<String, Integer> hops;
        Shock(JournalEvent.ShockwaveStarted s) {
            x = (float) s.x(); y = (float) s.y(); t0 = s.simTime();
            avg = (float) s.avgEdgeLenM(); hops = s.nodeHops();
        }
    }

    // ---------- geometry helpers (tested) ----------
    static float[][] offsetPoly(List<Point> pts, float off) {
        int n = pts.size();
        float[] xs = new float[n], ys = new float[n];
        for (int i = 0; i < n; i++) {
            Point prev = pts.get(Math.max(0, i - 1)), next = pts.get(Math.min(n - 1, i + 1));
            double dx = next.x() - prev.x(), dy = next.y() - prev.y();
            double l = Math.hypot(dx, dy); if (l < 1e-9) { dx = 1; dy = 0; l = 1; }
            xs[i] = (float) (pts.get(i).x() + (dy / l) * off);
            ys[i] = (float) (pts.get(i).y() - (dx / l) * off);
        }
        return new float[][] { xs, ys };
    }

    static List<Point> chaikin(List<Point> in, int iters) {
        List<Point> p = in;
        for (int it = 0; it < iters; it++) {
            List<Point> out = new ArrayList<>();
            out.add(p.get(0));
            for (int i = 0; i < p.size() - 1; i++) {
                Point a = p.get(i), b = p.get(i + 1);
                out.add(new Point(a.x() * 0.75 + b.x() * 0.25, a.y() * 0.75 + b.y() * 0.25));
                out.add(new Point(a.x() * 0.25 + b.x() * 0.75, a.y() * 0.25 + b.y() * 0.75));
            }
            out.add(p.get(p.size() - 1));
            p = out;
        }
        return p;
    }

    static float fitZoom(float gw, float gh, float vw, float vh) {
        return Math.max(gw / vw, gh / vh) * 1.15f;
    }

    private static float smoothstep(float t) { t = MathUtils.clamp(t, 0f, 1f); return t * t * (3f - 2f * t); }

    private static float[] lodWeights(float ppm) {
        float[] w = new float[4];
        if (ppm <= LOD_STOPS[0]) { w[0] = 1; return w; }
        if (ppm >= LOD_STOPS[3]) { w[3] = 1; return w; }
        for (int i = 0; i < 3; i++)
            if (ppm >= LOD_STOPS[i] && ppm < LOD_STOPS[i + 1]) {
                float t = smoothstep((ppm - LOD_STOPS[i]) / (LOD_STOPS[i + 1] - LOD_STOPS[i]));
                w[i] = 1 - t; w[i + 1] = t; return w;
            }
        w[3] = 1; return w;
    }

    // ---------- cameras / gfx ----------
    private final OrthographicCamera camera = new OrthographicCamera();
    private final OrthographicCamera hudCam = new OrthographicCamera();
    private final FitViewport worldVp = new FitViewport(1920, 1080, camera);
    private final FitViewport hudVp = new FitViewport(1920, 1080, hudCam);
    private float zoom = 1f;
    private final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private Texture carTex;
    private final Color tmp = new Color();
    private final Vector2 tmpV = new Vector2();
    private final ObjectMapper json = new ObjectMapper();

    // ---------- HUD widgets (fixed layout, logical px) ----------
    private final Rectangle btnPause = new Rectangle(), btnFit = new Rectangle(),
        btnPng = new Rectangle(), btnJson = new Rectangle();
    private final Rectangle[] mapRows = new Rectangle[5];
    private final Rectangle[] cityRows = new Rectangle[4];
    private final Rectangle[] togRows = new Rectangle[4];
    private final Rectangle cycPal = new Rectangle(), cycLod = new Rectangle(),
        actStep = new Rectangle(), actReset = new Rectangle();
    private final Slider[] sliders = new Slider[6];
    private Slider activeSlider = null;

    private static final class Slider {
        final Rectangle track = new Rectangle();
        final String label; final float min, max; final String fmt;
        final Supplier<Float> get; final Consumer<Float> set;
        Slider(String l, float mn, float mx, String f, Supplier<Float> g, Consumer<Float> s) {
            label = l; min = mn; max = mx; fmt = f; get = g; set = s;
        }
        float t() { return MathUtils.clamp((get.get() - min) / (max - min), 0f, 1f); }
    }

    private static final String[] MAP_IDS = { "braess", "riverside", "grid", "ring", "bend" };
    private static final String[] MAP_NAMES = { "Braess Lab", "Riverside (OSM)", "Grid City", "Ring City", "River Bend" };
    private static final String[] CITY_IDS = { "amsterdam", "manhattan", "shibuya", "paris" };
    private static final String[] CITY_NAMES = { "Amsterdam Canals", "Manhattan Midtown", "Shibuya Tokyo", "Paris Etoile" };
    private static final String[] CITY_BBOX = {
        "52.362,4.880,52.372,4.900", "40.748,-73.990,40.758,-73.975",
        "35.655,139.695,35.665,139.705", "48.870,2.285,48.880,2.300"
    };

    public FlowCityScreen() {
        graph = new RoadGraphLoader().load("braess");
        engine = new SimulationEngineImpl(graph, RunMode.REFERENCE, SignalMode.FIXED_TIME, 42L);
        engine.start();
        rebuildIndexes(graph);
        hudCam.position.set(960, 540, 0); hudCam.update();
        fitView(graph);

        Pixmap pm = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pm.setColor(Color.WHITE); pm.fill();
        carTex = new Texture(pm); pm.dispose();

        SimpleModule m = new SimpleModule();
        m.addSerializer(LatencySpec.class, new JsonSerializer<LatencySpec>() {
            @Override public void serialize(LatencySpec s, JsonGenerator g, SerializerProvider p) throws java.io.IOException {
                g.writeStartObject();
                if (s instanceof LatencySpec.Constant k) { g.writeStringField("type", "Constant"); g.writeNumberField("t0Min", k.t0Min()); }
                else if (s instanceof LatencySpec.Linear l) { g.writeStringField("type", "Linear"); g.writeNumberField("divisor", l.divisor()); }
                else if (s instanceof LatencySpec.Bpr b) { g.writeStringField("type", "Bpr"); g.writeNumberField("t0Min", b.t0Min()); g.writeNumberField("capacityVph", b.capacityVph()); }
                g.writeEndObject();
            }
        });
        json.registerModule(m); json.enable(SerializationFeature.INDENT_OUTPUT);

        layoutHud();
        Gdx.input.setInputProcessor(this);
    }

    private void layoutHud() {
        float bw = 104, bh = 32, y = 1080 - 39;
        btnJson.set(1910 - bw, y, bw, bh);
        btnPng.set(btnJson.x - bw - 8, y, bw, bh);
        btnFit.set(btnPng.x - bw - 8, y, bw, bh);
        btnPause.set(btnFit.x - bw - 8, y, bw, bh);
        float ry = 1080 - TOP_H - 30;
        for (int i = 0; i < 5; i++) { mapRows[i] = new Rectangle(10, ry - 26, RAIL_W - 20, 24); ry -= 26; }
        ry -= 22;
        for (int i = 0; i < 4; i++) { cityRows[i] = new Rectangle(10, ry - 26, RAIL_W - 20, 24); ry -= 26; }
        ry -= 26;
        sliders[0] = new Slider("Demand", 400, 8000, "%.0f/h", () -> (float) engine.settings().demandVph(),
            v -> engine.submit(new Command.SetDemand(Math.round(v / 100f) * 100f)));
        sliders[1] = new Slider("Theta", 0.3f, 14, "%.1f", () -> (float) engine.settings().theta(),
            v -> engine.submit(new Command.SetTheta(Math.round(v * 10f) / 10f)));
        sliders[2] = new Slider("Sim speed", 0.25f, 8, "%.2fx", () -> (float) engine.settings().timeScale(),
            v -> engine.submit(new Command.SetTimeScale(Math.round(v * 4f) / 4f)));
        sliders[3] = new Slider("Zoom", -1.7f, 1.7f, "%.2f", () -> (float) Math.log10(zoom),
            v -> { zoom = MathUtils.clamp((float) Math.pow(10, v), MIN_ZOOM, MAX_ZOOM); camera.zoom = zoom; camera.update(); });
        sliders[4] = new Slider("Road width", 0.6f, 2.2f, "%.2fx", () -> roadW,
            v -> { roadW = v; rebuildIndexes(graph); });
        sliders[5] = new Slider("Car size", 0.6f, 2.6f, "%.2fx", () -> carScale, v -> carScale = v);
        for (Slider s : sliders) { s.track.set(12, ry - 34, RAIL_W - 24, 22); ry -= 46; }
        ry -= 8;
        String[] togNames = { "Lane markings", "Place labels", "Grid", "Signal heads" };
        for (int i = 0; i < 4; i++) { togRows[i] = new Rectangle(10, ry - 24, RAIL_W - 20, 22); ry -= 24; }
        ry -= 12;
        cycPal.set(10, ry - 26, (RAIL_W - 26) / 2, 24);
        cycLod.set(cycPal.x + cycPal.width + 6, ry - 26, cycPal.width, 24); ry -= 32;
        actStep.set(10, ry - 28, (RAIL_W - 26) / 2, 26);
        actReset.set(actStep.x + actStep.width + 6, ry - 28, actStep.width, 26);
        float heatY = 8;
        // heat slider lives at rail bottom
        Slider hs = new Slider("Congestion heat", 0, 1, "%.2f", () -> heat, v -> heat = v);
        hs.track.set(12, heatY + 14, RAIL_W - 24, 22);
        sliders[5] = sliders[5]; // keep car size
        heatSlider = hs;
    }
    private Slider heatSlider;

    // ---------- graph sync ----------
    private void syncGraph() {
        RoadGraph cg = engine.currentGraph();
        if (cg == null || cg == graph) return;
        boolean mapChanged = !cg.mapId().equals(graph.mapId());
        graph = cg;
        rebuildIndexes(graph);
        if (mapChanged) { fitView(graph); shocks.clear(); drawNodeA = null; inspectId = null; inspectKind = 0; }
        if (graph.odPairs().isEmpty()) toast("WARNING: map has no OD pairs - no traffic will spawn");
    }

    private void rebuildIndexes(RoadGraph g) {
        edges.clear(); nodes.clear(); nodeRadius.clear();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (Edge e : g.edges()) ids.add(e.from() + "|" + e.to());
        for (Edge e : g.edges()) {
            boolean dual = ids.contains(e.to() + "|" + e.from());
            EdgeData d = new EdgeData(e, dual, roadW);
            edges.put(e.id(), d);
            float r = d.bodyW / 2f + (dual ? 1.2f : 0f) + 2f;
            nodeRadius.merge(e.from(), r, Math::max);
            nodeRadius.merge(e.to(), r, Math::max);
        }
        for (Node n : g.nodes()) { nodes.put(n.id(), n); nodeRadius.putIfAbsent(n.id(), 8f); }
    }

    private void fitView(RoadGraph g) {
        if (g == null) return;
        Bounds b = g.worldBounds();
        float gw = Math.max(1f, (float) (b.maxX() - b.minX()));
        float gh = Math.max(1f, (float) (b.maxY() - b.minY()));
        zoom = MathUtils.clamp(fitZoom(gw, gh, worldVp.getWorldWidth(), worldVp.getWorldHeight()), MIN_ZOOM, MAX_ZOOM);
        camera.zoom = zoom;
        camera.position.set((float) ((b.minX() + b.maxX()) / 2), (float) ((b.minY() + b.maxY()) / 2), 0);
        camera.update();
    }

    // ---------- render ----------
    @Override public void render(float delta) {
        worldVp.apply(false);
        Color b = bg();
        Gdx.gl.glClearColor(b.r, b.g, b.b, 1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        boolean paused = engine.settings().paused();
        if (!paused) {
            tickAccumulator += delta * engine.settings().timeScale();
            int n = Math.min((int) (tickAccumulator / DT), 5);
            if (n > 0) { engine.runTicks(n); tickAccumulator -= n * DT; }
        }
        syncGraph();
        WorldSnapshot snap = engine.latest();
        float alpha = paused ? 1f : MathUtils.clamp((float) (tickAccumulator / DT), 0f, 1f);

        for (JournalEvent e : engine.journalSince(lastJournalTick)) {
            if (e instanceof JournalEvent.ShockwaveStarted s) shocks.add(new Shock(s));
            ticker = e.getClass().getSimpleName() + " @t" + e.tick();
        }
        lastJournalTick = snap.tick() + 1;
        shocks.removeIf(s -> snap.simTime() - s.t0 > 6.5);

        Map<String, EdgeSnap> es = new HashMap<>();
        for (EdgeSnap e : snap.edges()) es.put(e.id(), e);

        float ppm = worldVp.getScreenWidth() / (1920f * zoom);
        float[] w = lodMode == 0 ? lodWeights(ppm) : forced(lodMode - 1);

        shapes.setProjectionMatrix(camera.combined);
        Gdx.gl.glLineWidth(2);

        // grid
        if (grid) {
            shapes.begin(ShapeRenderer.ShapeType.Line);
            tmp.set(dim()).mul(1, 1, 1, 0.10f); shapes.setColor(tmp);
            float step = 250f;
            Bounds bb = graph.worldBounds();
            for (float x = (float) Math.floor(bb.minX() / step) * step; x <= bb.maxX(); x += step)
                shapes.line(x, (float) bb.minY(), x, (float) bb.maxY());
            for (float y = (float) Math.floor(bb.minY() / step) * step; y <= bb.maxY(); y += step)
                shapes.line((float) bb.minX(), y, (float) bb.maxX(), y);
            shapes.end();
        }

        // pass 1: casings (curbs)
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (EdgeData d : edges.values()) {
            EdgeSnap s = es.get(d.edge.id());
            EdgeState st = s == null ? EdgeState.OPEN : s.state();
            if (st == EdgeState.REMOVED) { tmp.set(curb()).mul(1, 1, 1, 0.25f); }
            else tmp.set(curb());
            shapes.setColor(tmp);
            strokePoly(d, d.bodyW + 2.6f);
        }
        // pass 2: asphalt
        for (EdgeData d : edges.values()) {
            EdgeSnap s = es.get(d.edge.id());
            EdgeState st = s == null ? EdgeState.OPEN : s.state();
            if (st == EdgeState.REMOVED) continue;
            tmp.set(asphalt());
            if (st == EdgeState.CLOSING) tmp.lerp(busy(), 0.45f);
            else if (s != null && heat > 0) {
                float t = MathUtils.clamp((float) (s.flowVph() / 4000f), 0f, 1f);
                tmp.lerp(t < 0.5f ? free() : jam(), heat * 0.22f * t);
            }
            shapes.setColor(tmp);
            strokePoly(d, d.bodyW);
        }
        // junction discs
        for (Node n : nodes.values()) {
            float r = nodeRadius.getOrDefault(n.id(), 8f);
            shapes.setColor(asphalt());
            shapes.circle((float) n.x(), (float) n.y(), r, 24);
            tmp.set(curb()); shapes.setColor(tmp);
            shapes.circle((float) n.x(), (float) n.y(), r + 1.2f, 24);
            shapes.setColor(asphalt());
            shapes.circle((float) n.x(), (float) n.y(), r, 24);
        }
        shapes.end();

        // pass 3: lane markings (dashed) + edge lines
        if (marks && ppm > 0.05) {
            shapes.begin(ShapeRenderer.ShapeType.Filled);
            for (EdgeData d : edges.values()) {
                EdgeSnap s = es.get(d.edge.id());
                if (s != null && s.state() == EdgeState.REMOVED) continue;
                tmp.set(dash()).mul(1, 1, 1, 0.5f); shapes.setColor(tmp);
                int lanes = d.edge.lanes();
                for (int l = 1; l < lanes; l++)
                    dashed(d, (l - lanes / 2f) * LANE_W * roadW, 0.35f * roadW, 6f, 6f, snap.simTime());
                if (lanes == 1) dashed(d, 0, 0.3f * roadW, 6f, 8f, snap.simTime());
                if (ppm > 0.18) {
                    tmp.set(dash()).mul(1, 1, 1, 0.28f); shapes.setColor(tmp);
                    solidOffset(d, d.bodyW / 2f - 0.4f, 0.3f);
                    solidOffset(d, -d.bodyW / 2f + 0.4f, 0.3f);
                }
            }
            shapes.end();
        }

        // flow ribbons (LOD 0)
        if (w[0] > 0.02f) {
            shapes.begin(ShapeRenderer.ShapeType.Filled);
            for (EdgeData d : edges.values()) {
                EdgeSnap s = es.get(d.edge.id());
                if (s == null || s.state() == EdgeState.REMOVED) continue;
                float ratio = MathUtils.clamp((float) (s.meanSpeedMps() / (d.edge.kph() / 3.6)), 0f, 1f);
                tmp.set(jam()).lerp(free(), ratio).mul(1, 1, 1, 0.85f * w[0]);
                shapes.setColor(tmp);
                strokePoly(d, (3f + (float) s.flowVph() / 260f) / ppm);
            }
            shapes.end();
        }

        // shockwaves
        shapes.begin(ShapeRenderer.ShapeType.Line);
        for (Shock s : shocks) {
            double age = snap.simTime() - s.t0;
            float front = (float) (age / 0.3);
            float fade = MathUtils.clamp(1f - (float) (age / 6.5), 0f, 1f);
            tmp.set(shock()).mul(1, 1, 1, 0.8f * fade); shapes.setColor(tmp);
            shapes.circle(s.x, s.y, Math.max(1f, front * s.avg), 48);
            for (Map.Entry<String, Integer> h : s.hops.entrySet()) {
                if (Math.abs(h.getValue() - front) > 0.55f) continue;
                Node n = nodes.get(h.getKey()); if (n == null) continue;
                tmp.set(accent()).mul(1, 1, 1, fade); shapes.setColor(tmp);
                shapes.circle((float) n.x(), (float) n.y(), nodeRadius.getOrDefault(n.id(), 8f) + 6f, 24);
            }
        }
        shapes.end();

        // signal heads
        if (heads && ppm > 0.22f) {
            shapes.begin(ShapeRenderer.ShapeType.Filled);
            for (SignalSnap ss : snap.signals()) {
                EdgeData d = edges.get(ss.approachEdgeId()); if (d == null) continue;
                float[] p = pointAt(d, d.len - 10f);
                shapes.setColor(ss.green() ? free() : jam());
                shapes.circle(p[0], p[1], Math.max(1.5f, 2.2f / ppm * 0.2f + 1.5f), 12);
            }
            shapes.end();
        }

        // ---------- vehicles ----------
        batch.setProjectionMatrix(camera.combined);
        batch.begin();
        float carL = Math.max(4.6f * carScale, 3.2f / ppm);
        float carW = carL * 0.48f;
        // clumps (LOD 1)
        if (w[1] > 0.02f) {
            float bin = Math.max(30f, 46f / ppm);
            for (EdgeData d : edges.values()) {
                int nb = Math.max(1, (int) Math.ceil(d.len / bin));
                int[] cnt = new int[nb]; float[] sv = new float[nb];
                for (CarSnap car : snap.cars()) {
                    if (!d.edge.id().equals(car.edgeId()) || car.state() == CarState.PARKED) continue;
                    int i = MathUtils.clamp((int) (car.posM() / bin), 0, nb - 1);
                    cnt[i]++; sv[i] += (float) car.speedMps();
                }
                for (int i = 0; i < nb; i++) {
                    if (cnt[i] == 0) continue;
                    float[] p = pointAt(d, (i + 0.5f) * bin);
                    float ratio = MathUtils.clamp((sv[i] / cnt[i]) / (float) (d.edge.kph() / 3.6), 0f, 1f);
                    tmp.set(jam()).lerp(free(), ratio).mul(1, 1, 1, w[1]);
                    batch.setColor(tmp);
                    float pl = Math.min(bin * 0.8f, 60f / ppm), pw = (4f + (float) Math.sqrt(cnt[i]) * 2.4f) / ppm;
                    batch.draw(carTex, p[0] - pl / 2, p[1] - pw / 2, pl, pw);
                }
            }
        }
        // pips (LOD 2) + full cars (LOD 3)
        int pipEvery = 3;
        int idx = 0;
        for (CarSnap car : snap.cars()) {
            if (car.state() == CarState.PARKED) {
                Node n = nodes.get(car.parkedNodeId()); if (n == null) continue;
                float x = (float) n.x() + 20 + (car.parkSlot() % 8) * 8f * carScale;
                float y = (float) n.y() + 20 + (car.parkSlot() / 8) * 6f * carScale;
                tmp.set(parkedC()).mul(1, 1, 1, 0.7f); batch.setColor(tmp);
                batch.draw(carTex, x, y, carL * 0.8f, carW * 0.8f);
                continue;
            }
            EdgeData d = edges.get(car.edgeId()); if (d == null) continue;
            idx++;
            boolean pip = w[2] > 0.02f && w[3] < 0.98f && (idx % pipEvery != 0);
            float a = pip ? w[2] : w[3];
            if (a < 0.02f) continue;
            float pos = MathUtils.clamp((float) (car.prevPosM() + (car.posM() - car.prevPosM()) * alpha), 0f, d.len);
            float[] p = pointAt(d, pos);
            float ang = angleAt(d, pos);
            float off = (car.lane() - (d.edge.lanes() - 1) / 2f) * LANE_W * roadW;
            float x = p[0] - (float) Math.sin(ang) * off;
            float y = p[1] + (float) Math.cos(ang) * off;
            if (car.flashTicks() > 0) tmp.set(shock());
            else if (car.state() == CarState.STRANDED) tmp.set(busy());
            else {
                float ratio = MathUtils.clamp((float) (car.speedMps() / (d.edge.kph() / 3.6)), 0f, 1f);
                tmp.set(jam()).lerp(free(), ratio);
            }
            tmp.a = a; batch.setColor(tmp);
            float L = pip ? carL * 0.55f : carL, W = pip ? carW * 0.6f : carW;
            batch.draw(carTex, x - L / 2, y - W / 2, L / 2, W / 2, L, W, 1, 1,
                (float) Math.toDegrees(ang), 0, 0, 1, 1, false, false);
            if (!pip && ppm > 0.9f) {
                tmp.set(dash()).mul(1, 1, 1, 0.5f * a); batch.setColor(tmp);
                batch.draw(carTex, x - L * 0.1f, y - W * 0.28f, L * 0.28f, W * 0.56f);
            }
        }
        // labels
        if (labels && ppm > 0.07f) {
            font.setColor(text());
            font.getData().setScale(Math.max(0.4f, 12f / ppm / 15f));
            for (Node n : nodes.values())
                font.draw(batch, n.name(), (float) n.x() + 12f, (float) n.y() + nodeRadius.getOrDefault(n.id(), 8f) + 14f);
        }
        batch.end();

        // draw-tool preview
        if (drawNodeA != null && nodes.containsKey(drawNodeA) && mouseScreen.x >= 0) {
            Node a = nodes.get(drawNodeA);
            worldVp.unproject(tmpV.set(mouseScreen));
            shapes.begin(ShapeRenderer.ShapeType.Filled);
            shapes.setColor(free());
            shapes.rectLine((float) a.x(), (float) a.y(), tmpV.x, tmpV.y, 1.6f);
            shapes.end();
        }

        hudVp.apply();
        drawHud(snap, ppm, w);
        if (exportPngRequested) { exportPngRequested = false; savePng(); }
    }

    private static float[] forced(int level) {
        float[] w = new float[4]; w[MathUtils.clamp(level, 0, 3)] = 1; return w;
    }

    private void strokePoly(EdgeData d, float width) {
        for (int i = 0; i < d.xs.length - 1; i++)
            shapes.rectLine(d.xs[i], d.ys[i], d.xs[i + 1], d.ys[i + 1], width);
        for (int i = 1; i < d.xs.length - 1; i++)
            shapes.circle(d.xs[i], d.ys[i], width / 2f, 12);
    }

    private void solidOffset(EdgeData d, float off, float wdt) {
        for (int i = 0; i < d.xs.length - 1; i++) {
            float dx = d.xs[i + 1] - d.xs[i], dy = d.ys[i + 1] - d.ys[i];
            float l = (float) Math.hypot(dx, dy); if (l < 1e-6) continue;
            float nx = dy / l * off, ny = -dx / l * off;
            shapes.rectLine(d.xs[i] + nx, d.ys[i] + ny, d.xs[i + 1] + nx, d.ys[i + 1] + ny, wdt);
        }
    }

    private void dashed(EdgeData d, float off, float wdt, float dashLen, float gap, double time) {
        float phase = (float) ((time * 6) % (dashLen + gap));
        for (float s = -phase; s < d.len; s += dashLen + gap) {
            float a = Math.max(0, s), b2 = Math.min(d.len, s + dashLen);
            if (b2 <= a) continue;
            float[] p1 = pointAtOff(d, a, off), p2 = pointAtOff(d, b2, off);
            shapes.rectLine(p1[0], p1[1], p2[0], p2[1], wdt);
        }
    }

    private float[] pointAt(EdgeData d, float pos) { return pointAtOff(d, pos, 0); }

    private float[] pointAtOff(EdgeData d, float pos, float off) {
        pos = MathUtils.clamp(pos, 0f, d.len);
        int i = 0;
        while (i < d.cum.length - 2 && d.cum[i + 1] < pos) i++;
        float seg = Math.max(1e-6f, d.cum[i + 1] - d.cum[i]);
        float t = (pos - d.cum[i]) / seg;
        float dx = d.xs[i + 1] - d.xs[i], dy = d.ys[i + 1] - d.ys[i];
        float l = (float) Math.hypot(dx, dy); if (l < 1e-6) { dx = 1; dy = 0; l = 1; }
        return new float[] { d.xs[i] + dx * t + dy / l * off, d.ys[i] + dy * t - dx / l * off };
    }

    private float angleAt(EdgeData d, float pos) {
        pos = MathUtils.clamp(pos, 0f, d.len);
        int i = 0;
        while (i < d.cum.length - 2 && d.cum[i + 1] < pos) i++;
        return (float) Math.atan2(d.ys[i + 1] - d.ys[i], d.xs[i + 1] - d.xs[i]);
    }

    // ---------- HUD ----------
    private void drawHud(WorldSnapshot snap, float ppm, float[] w) {
        shapes.setProjectionMatrix(hudCam.combined);
        batch.setProjectionMatrix(hudCam.combined);
        font.getData().setScale(1.25f);
        Metrics m = snap.metrics();

        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(panel());
        shapes.rect(0, 1080 - TOP_H, 1920, TOP_H);
        shapes.rect(0, 0, RAIL_W, 1080 - TOP_H);
        shapes.rect(0, 0, 1920, BOT_H);
        shapes.setColor(curb());
        for (Rectangle r : new Rectangle[] { btnPause, btnFit, btnPng, btnJson }) shapes.rect(r.x, r.y, r.width, r.height);
        for (int i = 0; i < 5; i++) {
            shapes.setColor(MAP_IDS[i].equals(mapSource) ? accent() : curb());
            shapes.rect(mapRows[i].x, mapRows[i].y, mapRows[i].width, mapRows[i].height);
            if (MAP_IDS[i].equals(mapSource)) { shapes.setColor(panel()); shapes.rect(mapRows[i].x + 2, mapRows[i].y + 2, mapRows[i].width - 4, mapRows[i].height - 4); }
        }
        for (Rectangle r : cityRows) { shapes.setColor(curb()); shapes.rect(r.x, r.y, r.width, r.height); }
        for (int i = 0; i < 4; i++) {
            boolean on = i == 0 ? marks : i == 1 ? labels : i == 2 ? grid : heads;
            shapes.setColor(on ? accent() : curb());
            shapes.rect(togRows[i].x + togRows[i].width - 40, togRows[i].y + 3, 34, 16);
            shapes.setColor(panel());
            shapes.circle(togRows[i].x + togRows[i].width - (on ? 14 : 32), togRows[i].y + 11, 6, 12);
        }
        for (Rectangle r : new Rectangle[] { cycPal, cycLod, actStep, actReset }) { shapes.setColor(curb()); shapes.rect(r.x, r.y, r.width, r.height); }
        for (Slider s : sliders) drawSliderTrack(s);
        drawSliderTrack(heatSlider);
        if (inspectKind != 0) { shapes.setColor(panel()); shapes.rect(RAIL_W + 10, BOT_H + 10, 640, 150); }
        shapes.end();

        batch.begin();
        font.setColor(text());
        font.draw(batch, String.format("FlowCity  |  %s  |  tick %d  |  cars %d  |  commute %s min  |  thru %.0f/h  |  aborts %d%s",
            graph.name(), snap.tick(), m.activeCars(),
            Double.isNaN(m.measuredCommuteMin()) ? "--" : String.format("%.1f", m.measuredCommuteMin()),
            m.throughputVph(), m.abortsTotal(), engine.settings().paused() ? "  |  PAUSED" : ""), 12, 1080 - 16);
        font.draw(batch, engine.settings().paused() ? "Resume" : "Pause", btnPause.x + 12, btnPause.y + 22);
        font.draw(batch, "Fit", btnFit.x + 12, btnFit.y + 22);
        font.draw(batch, "PNG", btnPng.x + 12, btnPng.y + 22);
        font.draw(batch, "JSON", btnJson.x + 12, btnJson.y + 22);

        font.setColor(dim());
        font.draw(batch, "MAPS", 12, mapRows[0].y + mapRows[0].height + 20);
        for (int i = 0; i < 5; i++) {
            font.setColor(MAP_IDS[i].equals(mapSource) ? accent() : text());
            font.draw(batch, MAP_NAMES[i], mapRows[i].x + 8, mapRows[i].y + 18);
        }
        font.setColor(dim());
        font.draw(batch, fetching ? "LIVE OSM (fetching...)" : "LIVE OSM (cache-first)", 12, cityRows[0].y + cityRows[0].height + 20);
        font.setColor(text());
        for (int i = 0; i < 4; i++) font.draw(batch, CITY_NAMES[i], cityRows[i].x + 8, cityRows[i].y + 18);
        for (Slider s : sliders) drawSliderText(s);
        drawSliderText(heatSlider);
        font.setColor(text());
        String[] togNames = { "Lane markings", "Place labels", "Grid", "Signal heads" };
        for (int i = 0; i < 4; i++) font.draw(batch, togNames[i], togRows[i].x + 8, togRows[i].y + 17);
        font.draw(batch, PALETTE_NAMES[palIdx], cycPal.x + 8, cycPal.y + 18);
        font.draw(batch, lodMode == 0 ? "LOD auto" : "LOD " + (lodMode - 1), cycLod.x + 8, cycLod.y + 18);
        font.draw(batch, "Step", actStep.x + 8, actStep.y + 19);
        font.draw(batch, "Reset map", actReset.x + 8, actReset.y + 19);

        font.setColor(accent());
        font.draw(batch, "Tool: " + tool + "  (V/D/B)", RAIL_W + 14, 1080 - 66);
        font.setColor(dim());
        font.draw(batch, String.format("zoom %.3f  LOD %.0f%%  graph v%d  demand %.0f/h",
            zoom, (w[2] + w[3]) * 100, snap.graphVersion(), engine.settings().demandVph()), RAIL_W + 14, 1080 - 88);
        font.draw(batch, "drag pan | wheel zoom | F fit | Space pause | click inspect", RAIL_W + 14, BOT_H - 8);
        font.setColor(text());
        font.draw(batch, ticker, 1150, BOT_H - 8);
        if (graph.attribution() != null && graph.attribution().contains("OpenStreetMap"))
            font.draw(batch, "(c) OpenStreetMap contributors", 1560, BOT_H - 8);
        if (inspectKind != 0) {
            float ly = BOT_H + 145;
            for (String line : inspectorLines(snap)) { font.draw(batch, line, RAIL_W + 22, ly); ly -= 24; }
        }
        if (System.currentTimeMillis() < toastUntilMs) { font.setColor(accent()); font.draw(batch, toast, 760, 1080 - 66); }
        batch.end();
    }

    private void drawSliderTrack(Slider s) {
        shapes.setColor(curb()); shapes.rect(s.track.x, s.track.y + 8, s.track.width, 4);
        shapes.setColor(accent()); shapes.rect(s.track.x, s.track.y + 8, s.track.width * s.t(), 4);
        shapes.circle(s.track.x + s.track.width * s.t(), s.track.y + 10, 7, 14);
    }

    private void drawSliderText(Slider s) {
        font.setColor(dim()); font.draw(batch, s.label, s.track.x, s.track.y + 34);
        font.setColor(text());
        String v = String.format(s.fmt, s.get.get());
        font.draw(batch, v, s.track.x + s.track.width - 70, s.track.y + 34);
    }

    private List<String> inspectorLines(WorldSnapshot snap) {
        List<String> out = new ArrayList<>();
        if (inspectKind == 1) {
            EdgeData d = edges.get(inspectId);
            if (d == null) { inspectKind = 0; return out; }
            out.add("EDGE " + d.edge.name() + " [" + inspectId + "]");
            for (EdgeSnap s : snap.edges()) if (s.id().equals(inspectId))
                out.add(String.format("%s  flow %.0f/h  cars %d/%d  %.1f km/h  lat %.2f min",
                    s.state(), s.flowVph(), s.count(), s.jamCount(), s.meanSpeedMps() * 3.6, s.latencyMin()));
            out.add(String.format("%d lanes  %d km/h  %.0f m  %s", d.edge.lanes(), (int) d.edge.kph(), d.edge.lengthM(), d.dual ? "dual carriageway" : "single"));
        } else if (inspectKind == 2) {
            for (CarSnap car : snap.cars()) if (String.valueOf(car.id()).equals(inspectId)) {
                out.add("CAR #" + car.id() + "  " + car.state());
                out.add(String.format("edge %s  lane %d  %.1f km/h", car.edgeId(), car.lane(), car.speedMps() * 3.6));
                out.add(String.format("route %d  hop %d  flash %d", car.routeIdx(), car.hop(), car.flashTicks()));
            }
            if (out.isEmpty()) out.add("CAR #" + inspectId + " (completed/parked)");
        } else if (inspectKind == 3) {
            Node n = nodes.get(inspectId);
            if (n != null) {
                out.add("NODE " + n.name() + (n.signalised() ? "  [signalised]" : "  [priority]"));
                for (ParkingSnap p : snap.parking()) if (p.nodeId().equals(inspectId))
                    out.add(String.format("parking %d / %d", p.count(), p.capacity()));
            }
        }
        return out;
    }

    // ---------- input ----------
    @Override public boolean keyDown(int keycode) {
        float step = 120f * zoom;
        switch (keycode) {
            case Input.Keys.LEFT, Input.Keys.A -> camera.translate(-step, 0, 0);
            case Input.Keys.RIGHT -> camera.translate(step, 0, 0);
            case Input.Keys.UP, Input.Keys.W -> camera.translate(0, step, 0);
            case Input.Keys.DOWN, Input.Keys.S -> camera.translate(0, -step, 0);
            case Input.Keys.PLUS, Input.Keys.EQUALS -> zoom = MathUtils.clamp(zoom / 1.2f, MIN_ZOOM, MAX_ZOOM);
            case Input.Keys.MINUS -> zoom = MathUtils.clamp(zoom * 1.2f, MIN_ZOOM, MAX_ZOOM);
            case Input.Keys.F -> fitView(graph);
            case Input.Keys.V -> tool = "SELECT";
            case Input.Keys.D -> { tool = "DRAW"; drawNodeA = null; }
            case Input.Keys.B -> tool = "BULLDOZE";
            case Input.Keys.SPACE -> engine.submit(engine.settings().paused() ? new Command.Resume() : new Command.Pause());
            case Input.Keys.L -> loadSource("riverside");
            case Input.Keys.K -> loadSource("braess");
            case Input.Keys.ESCAPE -> { inspectKind = 0; drawNodeA = null; }
            default -> { return false; }
        }
        camera.zoom = zoom; camera.update();
        return true;
    }

    @Override public boolean mouseMoved(int x, int y) { mouseScreen.set(x, y); return false; }

    @Override public boolean scrolled(float ax, float ay) {
        zoom = MathUtils.clamp(zoom * (ay > 0 ? 1.15f : 1 / 1.15f), MIN_ZOOM, MAX_ZOOM);
        camera.zoom = zoom; camera.update();
        return true;
    }

    @Override public boolean touchDown(int x, int y, int pointer, int button) {
        hudVp.unproject(tmpV.set(x, y));
        float hx = tmpV.x, hy = tmpV.y;
        if (btnPause.contains(hx, hy)) { engine.submit(engine.settings().paused() ? new Command.Resume() : new Command.Pause()); return true; }
        if (btnFit.contains(hx, hy)) { fitView(graph); return true; }
        if (btnPng.contains(hx, hy)) { exportPngRequested = true; return true; }
        if (btnJson.contains(hx, hy)) { exportJson(); return true; }
        for (int i = 0; i < 5; i++) if (mapRows[i].contains(hx, hy)) { loadSource(MAP_IDS[i]); return true; }
        for (int i = 0; i < 4; i++) if (cityRows[i].contains(hx, hy)) { fetchCity(i); return true; }
        for (int i = 0; i < 4; i++) if (togRows[i].contains(hx, hy)) {
            if (i == 0) marks = !marks; else if (i == 1) labels = !labels; else if (i == 2) grid = !grid; else heads = !heads;
            return true;
        }
        if (cycPal.contains(hx, hy)) { palIdx = (palIdx + 1) % 3; return true; }
        if (cycLod.contains(hx, hy)) { lodMode = (lodMode + 1) % 5; return true; }
        if (actStep.contains(hx, hy)) { engine.runTicks(1); return true; }
        if (actReset.contains(hx, hy)) { loadSource(mapSource); return true; }
        for (Slider s : sliders) if (s.track.contains(hx, hy)) { activeSlider = s; applySlider(s, hx); return true; }
        if (heatSlider.track.contains(hx, hy)) { activeSlider = heatSlider; applySlider(heatSlider, hx); return true; }
        if (hx < RAIL_W || hy > 1080 - TOP_H || hy < BOT_H) return true;

        worldVp.unproject(tmpV.set(x, y));
        float wx = tmpV.x, wy = tmpV.y;
        float tol = Math.max(8f, 12f / (worldVp.getScreenWidth() / (1920f * zoom)));
        switch (tool) {
            case "DRAW" -> {
                String nd = nearestNode(wx, wy, tol * 1.5f);
                if (nd == null) { toast("Draw: click a junction"); return true; }
                if (drawNodeA == null) { drawNodeA = nd; toast("Origin " + nd + " - click second junction"); }
                else { if (!nd.equals(drawNodeA)) engine.submit(new Command.AddRoad(drawNodeA, nd, 2, 70.0, new LatencySpec.Linear(380.0))); drawNodeA = null; }
            }
            case "BULLDOZE" -> {
                String e = nearestEdge(wx, wy, tol);
                if (e != null) { engine.submit(new Command.RemoveRoad(e)); toast("Draining + removing " + e); }
            }
            default -> {
                String e = nearestEdge(wx, wy, tol);
                if (e != null) { inspectId = e; inspectKind = 1; return true; }
                String nd = nearestNode(wx, wy, tol * 1.5f);
                if (nd != null) { inspectId = nd; inspectKind = 3; return true; }
                for (CarSnap car : engine.latest().cars()) {
                    EdgeData d = edges.get(car.edgeId()); if (d == null) continue;
                    float[] p = pointAt(d, (float) car.posM());
                    if (Math.hypot(p[0] - wx, p[1] - wy) < tol) { inspectId = String.valueOf(car.id()); inspectKind = 2; return true; }
                }
                inspectKind = 0;
                panning = true; lastPan.set(x, y);
            }
        }
        return true;
    }

    private void applySlider(Slider s, float hx) {
        float t = MathUtils.clamp((hx - s.track.x) / s.track.width, 0f, 1f);
        s.set.accept(s.min + t * (s.max - s.min));
    }

    @Override public boolean touchDragged(int x, int y, int pointer) {
        mouseScreen.set(x, y);
        if (activeSlider != null) {
            hudVp.unproject(tmpV.set(x, y));
            applySlider(activeSlider, tmpV.x);
            return true;
        }
        if (panning) {
            float upp = (1920f * zoom) / Math.max(1, worldVp.getScreenWidth());
            camera.translate(-(x - lastPan.x) * upp, (y - lastPan.y) * upp, 0);
            camera.update();
            lastPan.set(x, y);
        }
        return true;
    }

    @Override public boolean touchUp(int x, int y, int pointer, int button) {
        activeSlider = null; panning = false; return true;
    }

    private String nearestNode(float x, float y, float tol) {
        String best = null; double bd = tol;
        for (Node n : nodes.values()) { double d = Math.hypot(n.x() - x, n.y() - y); if (d < bd) { bd = d; best = n.id(); } }
        return best;
    }

    private String nearestEdge(float x, float y, float tol) {
        String best = null; double bd = tol;
        for (EdgeData d : edges.values()) {
            if (d.edge.state() == EdgeState.REMOVED) continue;
            for (int i = 0; i < d.xs.length - 1; i++) {
                double dist = segDist(x, y, d.xs[i], d.ys[i], d.xs[i + 1], d.ys[i + 1]);
                if (dist < bd) { bd = dist; best = d.edge.id(); }
            }
        }
        return best;
    }

    private static double segDist(float px, float py, float ax, float ay, float bx, float by) {
        double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        double t = l2 == 0 ? 0 : MathUtils.clamp((float) (((px - ax) * dx + (py - ay) * dy) / l2), 0f, 1f);
        return Math.hypot(px - (ax + dx * t), py - (ay + dy * t));
    }

    // ---------- map sources ----------
    private void loadSource(String id) {
        mapSource = id;
        switch (id) {
            case "braess" -> engine.submit(new Command.LoadMap(new RoadGraphLoader().load("braess")));
            case "riverside" -> loadRiverside();
            case "grid" -> engine.submit(new Command.LoadMap(SyntheticMaps.gridCity()));
            case "ring" -> engine.submit(new Command.LoadMap(SyntheticMaps.ringCity()));
            case "bend" -> engine.submit(new Command.LoadMap(SyntheticMaps.riverBend()));
            default -> { }
        }
        engine.runTicks(1);
    }

    private void loadRiverside() {
        try (InputStream is = getClass().getResourceAsStream("/maps/riverside.json")) {
            if (is == null) { toast("Missing /maps/riverside.json"); return; }
            Path run = Paths.get("run"); Files.createDirectories(run);
            Path f = run.resolve("riverside-load.json");
            Files.copy(is, f, StandardCopyOption.REPLACE_EXISTING);
            engine.submit(new MapLoader().load(f));
            toast("Loading Riverside OSM...");
        } catch (Exception e) { Gdx.app.error("OSM", "load failed", e); toast("OSM load failed: " + e.getMessage()); }
    }

    private void fetchCity(int i) {
        if (fetching) { toast("Already fetching..."); return; }
        fetching = true;
        final String id = CITY_IDS[i], name = CITY_NAMES[i], bbox = CITY_BBOX[i];
        toast("Fetching " + name + " (cache-first)...");
        new Thread(() -> {
            try {
                Path dir = Paths.get("run", "osm-cache"); Files.createDirectories(dir);
                Path cache = dir.resolve(id + ".json");
                MapLoader loader = new MapLoader();
                Command.LoadMap cmd = Files.exists(cache) ? loader.load(cache) : loader.fetchAndLoad(bbox, cache);
                Gdx.app.postRunnable(() -> { mapSource = id; engine.submit(cmd); engine.runTicks(1); toast("Loaded " + name); });
            } catch (Exception e) {
                Gdx.app.error("OSM", "fetch failed " + id, e);
                Gdx.app.postRunnable(() -> toast("Fetch failed (offline?): " + name));
            } finally { fetching = false; }
        }, "osm-fetch-" + id).start();
    }

    // ---------- export ----------
    private void savePng() {
        try {
            int w = Gdx.graphics.getBackBufferWidth(), h = Gdx.graphics.getBackBufferHeight();
            Pixmap src = ScreenUtils.getFrameBufferPixmap(0, 0, w, h);
            Pixmap flip = new Pixmap(w, h, Pixmap.Format.RGBA8888);
            for (int y = 0; y < h; y++) flip.drawPixmap(src, 0, y, w, 1, 0, h - 1 - y, w, 1);
            Path run = Paths.get("run"); Files.createDirectories(run);
            Path out = run.resolve("flowcity-" + System.currentTimeMillis() + ".png");
            PixmapIO.writePNG(Gdx.files.absolute(out.toAbsolutePath().toString()), flip);
            src.dispose(); flip.dispose();
            toast("Saved " + out);
        } catch (Exception e) { Gdx.app.error("PNG", "export failed", e); }
    }

    private void exportJson() {
        try {
            Path run = Paths.get("run"); Files.createDirectories(run);
            Path out = run.resolve("flowcity-snapshot.json");
            Map<String, Object> doc = new HashMap<>();
            doc.put("graph", graph); doc.put("metrics", engine.latest().metrics()); doc.put("settings", engine.settings());
            json.writeValue(out.toFile(), doc);
            toast("Saved " + out);
        } catch (Exception e) { Gdx.app.error("JSON", "export failed", e); toast("JSON export failed"); }
    }

    private void toast(String msg) { toast = msg; toastUntilMs = System.currentTimeMillis() + 3500; }

    // ---------- lifecycle ----------
    @Override public void show() { Gdx.input.setInputProcessor(this); }
    @Override public void resize(int width, int height) { worldVp.update(width, height, false); hudVp.update(width, height, true); }
    @Override public void pause() { }
    @Override public void resume() { }
    @Override public void hide() { }
    @Override public void dispose() { engine.stop(); shapes.dispose(); batch.dispose(); font.dispose(); carTex.dispose(); }
}
