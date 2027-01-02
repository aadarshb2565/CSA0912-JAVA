package com.flowcity.ui;

// verbatim-marker: googlemaps-day-v2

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
import com.badlogic.gdx.graphics.Texture.TextureFilter;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * FlowCity screen — day-map cartography.
 * Roads: pixel-constant casing + fill passes, round joins, static surface (no animated
 * markings). Traffic is a colour layer on the fill. Cars are dots on the carriageway.
 * Landuse decor (water/parks/blocks) sits beneath roads; unknown maps get procedural
 * city blocks so OSM imports also read as maps. Street names appear on zoom-in, with a
 * scale bar, traffic legend and on-map zoom buttons. Maps pre-warm 30 sim-seconds.
 */
public class FlowCityScreen extends InputAdapter implements Screen {

    // ---------------- map themes ----------------
    private static final class Theme {
        final Color land, block, water, park, caseL, fillL, caseM, fillM, caseH, fillH,
            label, halo, grid, car, carHalo;
        Theme(int land, int block, int water, int park, int caseL, int fillL, int caseM,
              int fillM, int caseH, int fillH, int label, int halo, int grid, int car, int carHalo) {
            this.land = c(land); this.block = c(block); this.water = c(water); this.park = c(park);
            this.caseL = c(caseL); this.fillL = c(fillL); this.caseM = c(caseM); this.fillM = c(fillM);
            this.caseH = c(caseH); this.fillH = c(fillH); this.label = c(label); this.halo = c(halo);
            this.grid = c(grid); this.car = c(car); this.carHalo = c(carHalo);
        }
    }
    private static final Theme[] THEMES = {
        new Theme(0xf2efe9ff, 0xe7e4dcff, 0xaadaffff, 0xc9e7b9ff,
                  0xd6d3ccff, 0xffffffff, 0xe3cf8eff, 0xffe9a8ff, 0xe8a93cff, 0xffcf5aff,
                  0x4a4a4aff, 0xffffffff, 0xd8d4ccff, 0x22262bff, 0xffffffff),
        new Theme(0xf7f1e3ff, 0xefe6d0ff, 0xa8d4e6ff, 0xd3e6b8ff,
                  0xded2b8ff, 0xfffdf6ff, 0xe6c98fff, 0xffe6a3ff, 0xdfa63aff, 0xf7c453ff,
                  0x5a5142ff, 0xfffdf6ff, 0xe2d8c2ff, 0x2a2620ff, 0xfffdf6ff),
        new Theme(0x1d2126ff, 0x262b31ff, 0x14304aff, 0x1f3a2aff,
                  0x3a3f45ff, 0x2c3137ff, 0x565b60ff, 0x3a4046ff, 0x6b6f73ff, 0x4a5056ff,
                  0xbdc1c6ff, 0x1d2126ff, 0x2e343aff, 0xe8eaedff, 0x1d2126ff)
    };
    private static final String[] THEME_NAMES = { "Day", "Sand", "Night" };
    private int themeIdx = 0;
    private Theme th() { return THEMES[themeIdx]; }

    // ---------------- HUD chrome ----------------
    private static final Color HPANEL = c(0x10151cf2);
    private static final Color HBUTTON = c(0x3a4a5cff);
    private static final Color HTEXT = c(0xe9e3d7ff);
    private static final Color HDIM = c(0x8ea4baff);
    private static final Color HACC = c(0x22d3eeff);
    private static final Color HSHOCK = c(0xd946efff);
    private static final Color HPARK = c(0x3b82f6ff);
    private static final Color HFREE = c(0x34c759ff);
    private static final Color HJAM = c(0xe53935ff);

    // traffic ramp — static instances, zero per-frame allocation
    private static final Color TR_FREE = c(0x43a047ff);
    private static final Color TR_SLOW = c(0xff974dff);
    private static final Color TR_HEAVY = c(0xe53935ff);
    private static final Color TR_JAM = c(0x8e1b1bff);
    private static final Color[] TR_RAMP = { TR_FREE, TR_SLOW, TR_HEAVY, TR_JAM };
    private static final String[] TR_NAMES = { "Free", "Slow", "Heavy", "Jam" };

    private static Color c(int rgba) { return new Color(rgba); }

    private static final float[] LOD_STOPS = { 0.02f, 0.10f, 0.32f, 1.20f };
    private static final double DT = 1.0 / 30.0;
    private static final float MIN_ZOOM = 0.02f, MAX_ZOOM = 50f;
    private static final float RAIL_W = 300f, TOP_H = 46f, BOT_H = 28f;
    private static final int PREWARM_TICKS = 900;

    // ---------------- engine / world ----------------
    private final SimulationEngineImpl engine;
    private RoadGraph graph;
    private String mapSource = "braess";
    private final Map<String, EdgeData> edges = new HashMap<>();
    private final List<Road> roads = new ArrayList<>();
    private final Map<String, Road> roadByEdge = new HashMap<>();
    private final Map<String, Node> nodes = new HashMap<>();
    private MapDecor.Decor decor = MapDecor.Decor.EMPTY;
    private final List<Shock> shocks = new ArrayList<>();
    private long lastJournalTick = 0;
    private String ticker = "";
    private double tickAccumulator = 0;
    private String drawNodeA = null;
    private String inspectId = null;
    private int inspectKind = 0;
    private String toast = "";
    private long toastUntilMs = 0;
    private boolean exportPngRequested = false;
    private String tool = "SELECT";
    private volatile boolean fetching = false;
    private final Vector2 mouseScreen = new Vector2(-1, -1);
    private final Vector2 lastPan = new Vector2();
    private boolean panning = false;

    private float roadW = 1.0f, carScale = 1.0f, heat = 0.85f;
    private boolean trafficOn = true, labels = true, grid = false, heads = true;

    private static final class EdgeData {
        final Edge edge; final float[] xs, ys, cum; final float len; final int cls;
        EdgeData(Edge e) {
            edge = e;
            List<Point> p = e.polyline();
            xs = new float[p.size()]; ys = new float[p.size()]; cum = new float[p.size()];
            for (int i = 0; i < p.size(); i++) { xs[i] = (float) p.get(i).x(); ys[i] = (float) p.get(i).y(); }
            for (int i = 1; i < p.size(); i++)
                cum[i] = cum[i - 1] + (float) Math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]);
            len = Math.max(1f, cum[cum.length - 1]);
            cls = (e.lanes() >= 3 || e.kph() >= 65) ? 2 : (e.kph() >= 45 ? 1 : 0);
        }
    }

    private static final class Road {
        final EdgeData a, b; final float px;
        Road(EdgeData a, EdgeData b) {
            this.a = a; this.b = b;
            int lanes = a.edge.lanes() + (b != null ? b.edge.lanes() : 0);
            int cls = Math.max(a.cls, b != null ? b.cls : 0);
            px = cls == 2 ? 8f : cls == 1 ? 6f : (lanes >= 3 ? 5.5f : 4.2f);
        }
    }

    private static final class Shock {
        final float x, y, avg; final double t0; final Map<String, Integer> hops;
        Shock(JournalEvent.ShockwaveStarted s) {
            x = (float) s.x(); y = (float) s.y(); t0 = s.simTime();
            avg = (float) s.avgEdgeLenM(); hops = s.nodeHops();
        }
    }

    // ---------------- geometry helpers (tested) ----------------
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

    // ---------------- cameras / gfx ----------------
    private final OrthographicCamera camera = new OrthographicCamera();
    private final OrthographicCamera hudCam = new OrthographicCamera();
    private final FitViewport worldVp = new FitViewport(1920, 1080, camera);
    private final FitViewport hudVp = new FitViewport(1920, 1080, hudCam);
    private float zoom = 1f;
    private final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final GlyphLayout glyph = new GlyphLayout();
    private Texture carTex;
    private final Color tmp = new Color();
    private final Color tmp2 = new Color();
    private final Vector2 tmpV = new Vector2();
    private final ObjectMapper json = new ObjectMapper();
    private final Set<String> labelSeen = new HashSet<>();
    private final float[][] labelSlots = new float[96][2];
    private int labelCount = 0;

    // ---------------- HUD widgets ----------------
    private final Rectangle btnPause = new Rectangle(), btnFit = new Rectangle(),
        btnPng = new Rectangle(), btnJson = new Rectangle(),
        btnZoomIn = new Rectangle(), btnZoomOut = new Rectangle();
    private final Rectangle[] mapRows = new Rectangle[5];
    private final Rectangle[] cityRows = new Rectangle[4];
    private final Rectangle[] togRows = new Rectangle[4];
    private final Rectangle cycTheme = new Rectangle(), actWarm = new Rectangle(),
        actStep = new Rectangle(), actReset = new Rectangle();
    private final Slider[] sliders = new Slider[6];
    private Slider heatSlider;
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
        decor = MapDecor.forMap(graph);
        hudCam.position.set(960, 540, 0); hudCam.update();
        fitView(graph);
        engine.runTicks(PREWARM_TICKS);

        Pixmap pm = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pm.setColor(Color.WHITE); pm.fill();
        carTex = new Texture(pm); pm.dispose();
        font.getRegion().getTexture().setFilter(TextureFilter.Linear, TextureFilter.Linear);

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
        btnZoomIn.set(1920 - 58, 560, 42, 42);
        btnZoomOut.set(1920 - 58, 512, 42, 42);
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
        sliders[4] = new Slider("Road width", 0.6f, 2.2f, "%.2fx", () -> roadW, v -> roadW = v);
        sliders[5] = new Slider("Car size", 0.6f, 2.6f, "%.2fx", () -> carScale, v -> carScale = v);
        for (Slider s : sliders) { s.track.set(12, ry - 34, RAIL_W - 24, 22); ry -= 46; }
        ry -= 8;
        for (int i = 0; i < 4; i++) { togRows[i] = new Rectangle(10, ry - 24, RAIL_W - 20, 22); ry -= 24; }
        ry -= 12;
        cycTheme.set(10, ry - 26, (RAIL_W - 26) / 2, 24);
        actWarm.set(cycTheme.x + cycTheme.width + 6, ry - 26, cycTheme.width, 24); ry -= 32;
        actStep.set(10, ry - 28, (RAIL_W - 26) / 2, 26);
        actReset.set(actStep.x + actStep.width + 6, ry - 28, actStep.width, 26);
        heatSlider = new Slider("Congestion heat", 0, 1, "%.2f", () -> heat, v -> heat = v);
        heatSlider.track.set(12, 22, RAIL_W - 24, 22);
    }

    // ---------------- graph sync ----------------
    private void syncGraph() {
        RoadGraph cg = engine.currentGraph();
        if (cg == null || cg == graph) return;
        boolean mapChanged = !cg.mapId().equals(graph.mapId());
        graph = cg;
        rebuildIndexes(graph);
        if (mapChanged) {
            decor = MapDecor.forMap(graph);
            fitView(graph);
            shocks.clear(); drawNodeA = null; inspectId = null; inspectKind = 0;
            engine.runTicks(PREWARM_TICKS);
        }
        if (graph.odPairs().isEmpty()) toast("WARNING: map has no OD pairs - no traffic will spawn");
    }

    private void rebuildIndexes(RoadGraph g) {
        edges.clear(); nodes.clear(); roads.clear(); roadByEdge.clear();
        for (Edge e : g.edges()) edges.put(e.id(), new EdgeData(e));
        for (Node n : g.nodes()) nodes.put(n.id(), n);
        Set<String> seen = new HashSet<>();
        for (Edge e : g.edges()) {
            String key = e.from().compareTo(e.to()) <= 0 ? e.from() + "|" + e.to() : e.to() + "|" + e.from();
            if (!seen.add(key)) continue;
            EdgeData a = edges.get(e.id());
            EdgeData b = null;
            for (Edge o : g.edges())
                if (o.from().equals(e.to()) && o.to().equals(e.from())) { b = edges.get(o.id()); break; }
            Road r = new Road(a, b);
            roads.add(r);
            roadByEdge.put(a.edge.id(), r);
            if (b != null) roadByEdge.put(b.edge.id(), r);
        }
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

    // ---------------- render ----------------
    @Override public void render(float delta) {
        worldVp.apply(false);
        Theme t = th();
        Gdx.gl.glClearColor(t.land.r, t.land.g, t.land.b, 1);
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
        float zs = MathUtils.clamp((float) Math.pow(ppm / 0.3, 0.35), 0.8f, 2.0f);

        shapes.setProjectionMatrix(camera.combined);

        // ---- landuse decor ----
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(t.water);
        for (int i = 0; i < decor.water.length; i += 6)
            shapes.triangle(decor.water[i], decor.water[i + 1], decor.water[i + 2], decor.water[i + 3], decor.water[i + 4], decor.water[i + 5]);
        for (float[] ci : decor.waterCircles) shapes.circle(ci[0], ci[1], ci[2], 48);
        shapes.setColor(t.park);
        for (int i = 0; i < decor.park.length; i += 6)
            shapes.triangle(decor.park[i], decor.park[i + 1], decor.park[i + 2], decor.park[i + 3], decor.park[i + 4], decor.park[i + 5]);
        for (float[] ci : decor.parkCircles) shapes.circle(ci[0], ci[1], ci[2], 48);
        shapes.setColor(t.block);
        for (float[] r : decor.blocks) shapes.rect(r[0], r[1], r[2], r[3]);
        shapes.end();

        // ---- roads: casing pass then fill pass ----
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (Road r : roads) {
            EdgeSnap sa = es.get(r.a.edge.id());
            EdgeSnap sb = r.b != null ? es.get(r.b.edge.id()) : null;
            boolean removed = state(sa) == EdgeState.REMOVED && (sb == null || state(sb) == EdgeState.REMOVED);
            if (removed) tmp.set(t.caseL).mul(1, 1, 1, 0.45f);
            else tmp.set(casing(t, r));
            shapes.setColor(tmp);
            strokePoly(r.a, (r.px * roadW * zs + 2.6f) / ppm);
        }
        for (Road r : roads) {
            EdgeSnap sa = es.get(r.a.edge.id());
            EdgeSnap sb = r.b != null ? es.get(r.b.edge.id()) : null;
            boolean removed = state(sa) == EdgeState.REMOVED && (sb == null || state(sb) == EdgeState.REMOVED);
            if (removed) continue;
            boolean closing = state(sa) == EdgeState.CLOSING || state(sb) == EdgeState.CLOSING;
            tmp.set(fill(t, r));
            if (closing) tmp.set(0xffb300ff);
            else if (trafficOn && heat > 0) {
                EdgeSnap live = sa != null && sa.count() > 0 ? sa : sb;
                if (live != null && live.count() > 0) {
                    float ratio = MathUtils.clamp((float) (live.meanSpeedMps() / (r.a.edge.kph() / 3.6)), 0f, 1f);
                    tmp2.set(trafficColor(ratio, live.jamCount() > 0));
                    tmp.lerp(tmp2, heat);
                }
            }
            shapes.setColor(tmp);
            strokePoly(r.a, (r.px * roadW * zs) / ppm);
        }
        if (heads && ppm > 0.22f) {
            for (SignalSnap ss : snap.signals()) {
                EdgeData d = edges.get(ss.approachEdgeId()); if (d == null) continue;
                float[] p = pointAt(d, d.len - 8f);
                shapes.setColor(ss.green() ? HFREE : HJAM);
                shapes.circle(p[0], p[1], 2.2f / ppm, 12);
            }
        }
        // ---- cars: halo + dot ----
        float carR = MathUtils.clamp(2.6f * carScale * zs, 2.0f, 7f) / ppm;
        for (CarSnap car : snap.cars()) {
            if (car.state() == CarState.PARKED) {
                Node n = nodes.get(car.parkedNodeId()); if (n == null) continue;
                float x = (float) n.x() + 18 + (car.parkSlot() % 8) * 7f;
                float y = (float) n.y() + 18 + (car.parkSlot() / 8) * 6f;
                shapes.setColor(HPARK);
                shapes.rect(x, y, carR * 1.6f, carR * 1.2f);
                continue;
            }
            EdgeData d = edges.get(car.edgeId()); if (d == null) continue;
            float pos = MathUtils.clamp((float) (car.prevPosM() + (car.posM() - car.prevPosM()) * alpha), 0f, d.len);
            float[] p = pointAt(d, pos);
            float ang = angleAt(d, pos);
            Road rr = roadByEdge.get(car.edgeId());
            float half = rr != null ? (rr.px * roadW * zs * 0.5f - 1f) / ppm : 4f / ppm;
            float off = MathUtils.clamp((car.lane() - (d.edge.lanes() - 1) / 2f) * 3.3f, -half, half);
            float x = p[0] - (float) Math.sin(ang) * off;
            float y = p[1] + (float) Math.cos(ang) * off;
            shapes.setColor(t.carHalo);
            shapes.circle(x, y, carR + 1.1f / ppm, 12);
            if (car.flashTicks() > 0) tmp.set(HSHOCK);
            else if (car.state() == CarState.STRANDED) tmp.set(0xff2d78ff);
            else tmp.set(t.car);
            shapes.setColor(tmp);
            shapes.circle(x, y, carR, 12);
        }
        shapes.end();

        // ---- street name labels (world space, constant pixel size, zoom-gated) ----
        if (labels && ppm > 0.45f) {
            batch.setProjectionMatrix(camera.combined);
            batch.begin();
            float fs = 11f / (15f * ppm);
            float halo = 1f / ppm;
            font.getData().setScale(fs);
            labelSeen.clear();
            for (Road r : roads) {
                String name = r.a.edge.name();
                if (name == null || name.isEmpty() || !labelSeen.add(name)) continue;
                if (r.a.len * ppm < 130f) continue;
                float[] p = pointAt(r.a, r.a.len * 0.5f);
                glyph.setText(font, name);
                float lx = p[0] - glyph.width / 2f, ly = p[1] + glyph.height / 2f + 2f / ppm;
                font.setColor(t.halo);
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++)
                    if (dx != 0 || dy != 0) font.draw(batch, name, lx + dx * halo, ly + dy * halo);
                font.setColor(t.label);
                font.draw(batch, name, lx, ly);
            }
            font.getData().setScale(1.25f);
            batch.end();
        }

        // ---- line overlays ----
        shapes.begin(ShapeRenderer.ShapeType.Line);
        if (grid) {
            tmp.set(t.grid); shapes.setColor(tmp);
            float step = 250f;
            Bounds bb = graph.worldBounds();
            for (float x = (float) Math.floor(bb.minX() / step) * step; x <= bb.maxX(); x += step)
                shapes.line(x, (float) bb.minY(), x, (float) bb.maxY());
            for (float y = (float) Math.floor(bb.minY() / step) * step; y <= bb.maxY(); y += step)
                shapes.line((float) bb.minX(), y, (float) bb.maxX(), y);
        }
        for (Shock s : shocks) {
            double age = snap.simTime() - s.t0;
            float front = (float) (age / 0.3);
            float fade = MathUtils.clamp(1f - (float) (age / 6.5), 0f, 1f);
            tmp.set(HSHOCK).mul(1, 1, 1, 0.8f * fade); shapes.setColor(tmp);
            shapes.circle(s.x, s.y, Math.max(1f, front * s.avg), 64);
        }
        if (drawNodeA != null && nodes.containsKey(drawNodeA) && mouseScreen.x >= 0) {
            Node a = nodes.get(drawNodeA);
            worldVp.unproject(tmpV.set(mouseScreen));
            shapes.setColor(HFREE);
            shapes.line((float) a.x(), (float) a.y(), tmpV.x, tmpV.y);
        }
        shapes.end();

        hudVp.apply();
        drawHud(snap, ppm);
        if (exportPngRequested) { exportPngRequested = false; savePng(); }
    }

    private static EdgeState state(EdgeSnap s) { return s == null ? EdgeState.OPEN : s.state(); }

    private Color casing(Theme t, Road r) {
        int cls = Math.max(r.a.cls, r.b != null ? r.b.cls : 0);
        return cls == 2 ? t.caseH : cls == 1 ? t.caseM : t.caseL;
    }

    private Color fill(Theme t, Road r) {
        int cls = Math.max(r.a.cls, r.b != null ? r.b.cls : 0);
        return cls == 2 ? t.fillH : cls == 1 ? t.fillM : t.fillL;
    }

    private static Color trafficColor(float ratio, boolean jam) {
        if (jam || ratio < 0.15f) return TR_JAM;
        if (ratio < 0.4f) return TR_HEAVY;
        if (ratio < 0.7f) return TR_SLOW;
        return TR_FREE;
    }

    private void strokePoly(EdgeData d, float width) {
        for (int i = 0; i < d.xs.length - 1; i++)
            shapes.rectLine(d.xs[i], d.ys[i], d.xs[i + 1], d.ys[i + 1], width);
        for (int i = 1; i < d.xs.length - 1; i++)
            shapes.circle(d.xs[i], d.ys[i], width / 2f, 16);
        shapes.circle(d.xs[0], d.ys[0], width / 2f, 16);
        shapes.circle(d.xs[d.xs.length - 1], d.ys[d.ys.length - 1], width / 2f, 16);
    }

    private float[] pointAt(EdgeData d, float pos) {
        pos = MathUtils.clamp(pos, 0f, d.len);
        int i = 0;
        while (i < d.cum.length - 2 && d.cum[i + 1] < pos) i++;
        float t = (pos - d.cum[i]) / Math.max(1e-6f, d.cum[i + 1] - d.cum[i]);
        return new float[] { d.xs[i] + (d.xs[i + 1] - d.xs[i]) * t, d.ys[i] + (d.ys[i + 1] - d.ys[i]) * t };
    }

    private float angleAt(EdgeData d, float pos) {
        pos = MathUtils.clamp(pos, 0f, d.len);
        int i = 0;
        while (i < d.cum.length - 2 && d.cum[i + 1] < pos) i++;
        return (float) Math.atan2(d.ys[i + 1] - d.ys[i], d.xs[i + 1] - d.xs[i]);
    }

    // ---------------- HUD ----------------
    private void drawHud(WorldSnapshot snap, float ppm) {
        shapes.setProjectionMatrix(hudCam.combined);
        batch.setProjectionMatrix(hudCam.combined);
        font.getData().setScale(1.25f);
        Metrics m = snap.metrics();
        Theme t = th();

        // scale bar: both viewports are 1920 logical wide, so 1 logical px = zoom metres
        float target = 120f * zoom;
        float pow = (float) Math.pow(10, Math.floor(Math.log10(Math.max(1e-6f, target))));
        float nice = pow;
        if (target / pow >= 5) nice = 5 * pow; else if (target / pow >= 2) nice = 2 * pow;
        float barPx = nice / zoom;
        float sbX = RAIL_W + 16, sbY = BOT_H + 16;

        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(HPANEL);
        shapes.rect(0, 1080 - TOP_H, 1920, TOP_H);
        shapes.rect(0, 0, RAIL_W, 1080 - TOP_H);
        shapes.rect(0, 0, 1920, BOT_H);
        shapes.setColor(HBUTTON);
        for (Rectangle r : new Rectangle[] { btnPause, btnFit, btnPng, btnJson, btnZoomIn, btnZoomOut })
            shapes.rect(r.x, r.y, r.width, r.height);
        for (int i = 0; i < 5; i++) {
            shapes.setColor(MAP_IDS[i].equals(mapSource) ? HACC : HBUTTON);
            shapes.rect(mapRows[i].x, mapRows[i].y, mapRows[i].width, mapRows[i].height);
            if (MAP_IDS[i].equals(mapSource)) { shapes.setColor(HPANEL); shapes.rect(mapRows[i].x + 2, mapRows[i].y + 2, mapRows[i].width - 4, mapRows[i].height - 4); }
        }
        for (Rectangle r : cityRows) { shapes.setColor(HBUTTON); shapes.rect(r.x, r.y, r.width, r.height); }
        for (int i = 0; i < 4; i++) {
            boolean on = i == 0 ? trafficOn : i == 1 ? labels : i == 2 ? grid : heads;
            shapes.setColor(on ? HACC : HBUTTON);
            shapes.rect(togRows[i].x + togRows[i].width - 40, togRows[i].y + 3, 34, 16);
            shapes.setColor(HPANEL);
            shapes.circle(togRows[i].x + togRows[i].width - (on ? 14 : 32), togRows[i].y + 11, 6, 12);
        }
        for (Rectangle r : new Rectangle[] { cycTheme, actWarm, actStep, actReset }) { shapes.setColor(HBUTTON); shapes.rect(r.x, r.y, r.width, r.height); }
        for (Slider s : sliders) drawSliderTrack(s);
        drawSliderTrack(heatSlider);
        // scale bar on map
        shapes.setColor(t.label);
        shapes.rect(sbX, sbY, barPx, 3);
        shapes.rect(sbX, sbY, 2, 9);
        shapes.rect(sbX + barPx - 2, sbY, 2, 9);
        // traffic legend on map
        if (trafficOn) {
            for (int i = 0; i < 4; i++) {
                shapes.setColor(TR_RAMP[i]);
                shapes.circle(1920 - 460 + i * 112, BOT_H + 20, 5.5f, 12);
            }
        }
        if (inspectKind != 0) { shapes.setColor(HPANEL); shapes.rect(RAIL_W + 10, BOT_H + 10, 640, 150); }
        shapes.end();

        batch.begin();
        // place labels with halo at fixed pixel size
        if (labels && ppm > 0.06f) {
            font.getData().setScale(1.0f);
            labelCount = 0;
            for (Node n : nodes.values()) {
                String name = n.name();
                if (name == null || name.isEmpty()) continue;
                boolean major = n.signalised() || !name.startsWith("Jct");
                if (ppm < 0.35 && !major) continue;
                if (ppm < 0.15 && name.startsWith("Jct")) continue;
                tmpV.set((float) n.x(), (float) n.y());
                worldVp.project(tmpV);
                hudVp.unproject(tmpV);
                float lx = tmpV.x + 8, ly = tmpV.y + 14;
                if (lx < RAIL_W || lx > 1900 || ly < BOT_H || ly > 1080 - TOP_H) continue;
                if (inspectKind != 0 && lx < RAIL_W + 660 && ly < BOT_H + 170) continue;
                boolean clash = false;
                for (int i = 0; i < labelCount; i++)
                    if (Math.abs(labelSlots[i][0] - lx) < 90 && Math.abs(labelSlots[i][1] - ly) < 18) { clash = true; break; }
                if (clash) continue;
                if (labelCount < labelSlots.length) { labelSlots[labelCount][0] = lx; labelSlots[labelCount][1] = ly; labelCount++; }
                font.setColor(t.halo);
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++)
                    if (dx != 0 || dy != 0) font.draw(batch, name, lx + dx, ly + dy);
                font.setColor(t.label);
                font.draw(batch, name, lx, ly);
            }
            font.getData().setScale(1.25f);
        }
        // scale bar + legend text (on map, theme label colour)
        font.setColor(t.label);
        font.getData().setScale(1.0f);
        font.draw(batch, nice >= 1000 ? String.format("%.0f km", nice / 1000) : String.format("%.0f m", nice), sbX, sbY + 26);
        if (trafficOn)
            for (int i = 0; i < 4; i++) font.draw(batch, TR_NAMES[i], 1920 - 448 + i * 112, BOT_H + 26);
        font.getData().setScale(1.25f);

        font.setColor(HTEXT);
        font.draw(batch, String.format("FlowCity  |  %s  |  tick %d  |  cars %d  |  commute %s min  |  thru %.0f/h  |  aborts %d%s",
            graph.name(), snap.tick(), m.activeCars(),
            Double.isNaN(m.measuredCommuteMin()) ? "--" : String.format("%.1f", m.measuredCommuteMin()),
            m.throughputVph(), m.abortsTotal(), engine.settings().paused() ? "  |  PAUSED" : ""), 12, 1080 - 16);
        font.draw(batch, engine.settings().paused() ? "Resume" : "Pause", btnPause.x + 12, btnPause.y + 22);
        font.draw(batch, "Fit", btnFit.x + 12, btnFit.y + 22);
        font.draw(batch, "PNG", btnPng.x + 12, btnPng.y + 22);
        font.draw(batch, "JSON", btnJson.x + 12, btnJson.y + 22);
        font.draw(batch, "+", btnZoomIn.x + 15, btnZoomIn.y + 30);
        font.draw(batch, "-", btnZoomOut.x + 17, btnZoomOut.y + 30);
        font.setColor(HDIM);
        font.draw(batch, "MAPS", 12, mapRows[0].y + mapRows[0].height + 20);
        for (int i = 0; i < 5; i++) {
            font.setColor(MAP_IDS[i].equals(mapSource) ? HACC : HTEXT);
            font.draw(batch, MAP_NAMES[i], mapRows[i].x + 8, mapRows[i].y + 18);
        }
        font.setColor(HDIM);
        font.draw(batch, fetching ? "LIVE OSM (fetching...)" : "LIVE OSM (cache-first)", 12, cityRows[0].y + cityRows[0].height + 20);
        font.setColor(HTEXT);
        for (int i = 0; i < 4; i++) font.draw(batch, CITY_NAMES[i], cityRows[i].x + 8, cityRows[i].y + 18);
        for (Slider s : sliders) drawSliderText(s);
        drawSliderText(heatSlider);
        font.setColor(HTEXT);
        String[] togNames = { "Traffic layer", "Place labels", "Grid", "Signal heads" };
        for (int i = 0; i < 4; i++) font.draw(batch, togNames[i], togRows[i].x + 8, togRows[i].y + 17);
        font.draw(batch, THEME_NAMES[themeIdx], cycTheme.x + 8, cycTheme.y + 18);
        font.draw(batch, "Warm +30s", actWarm.x + 8, actWarm.y + 18);
        font.draw(batch, "Step", actStep.x + 8, actStep.y + 19);
        font.draw(batch, "Reset map", actReset.x + 8, actReset.y + 19);
        font.setColor(HACC);
        font.draw(batch, "Tool: " + tool + "  (V/D/B)", RAIL_W + 14, 1080 - 66);
        font.setColor(HDIM);
        font.draw(batch, String.format("zoom %.3f  cars %d  graph v%d  demand %.0f/h",
            zoom, m.activeCars(), snap.graphVersion(), engine.settings().demandVph()), RAIL_W + 14, 1080 - 88);
        font.draw(batch, "drag pan | wheel zoom | F fit | Space pause | click inspect", RAIL_W + 14, BOT_H - 8);
        font.setColor(HTEXT);
        font.draw(batch, ticker, 1150, BOT_H - 8);
        if (graph.attribution() != null && graph.attribution().contains("OpenStreetMap"))
            font.draw(batch, "(c) OpenStreetMap contributors", 1560, BOT_H - 8);
        if (inspectKind != 0) {
            float ly = BOT_H + 145;
            for (String line : inspectorLines(snap)) { font.draw(batch, line, RAIL_W + 22, ly); ly -= 24; }
        }
        if (System.currentTimeMillis() < toastUntilMs) { font.setColor(HACC); font.draw(batch, toast, 760, 1080 - 66); }
        batch.end();
    }

    private void drawSliderTrack(Slider s) {
        shapes.setColor(HBUTTON); shapes.rect(s.track.x, s.track.y + 8, s.track.width, 4);
        shapes.setColor(HACC); shapes.rect(s.track.x, s.track.y + 8, s.track.width * s.t(), 4);
        shapes.circle(s.track.x + s.track.width * s.t(), s.track.y + 10, 7, 14);
    }

    private void drawSliderText(Slider s) {
        font.setColor(HDIM); font.draw(batch, s.label, s.track.x, s.track.y + 34);
        font.setColor(HTEXT);
        font.draw(batch, String.format(s.fmt, s.get.get()), s.track.x + s.track.width - 70, s.track.y + 34);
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
            out.add(String.format("%d lanes  %d km/h  %.0f m", d.edge.lanes(), (int) d.edge.kph(), d.edge.lengthM()));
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

    // ---------------- input ----------------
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
        if (btnZoomIn.contains(hx, hy)) { zoom = MathUtils.clamp(zoom / 1.35f, MIN_ZOOM, MAX_ZOOM); camera.zoom = zoom; camera.update(); return true; }
        if (btnZoomOut.contains(hx, hy)) { zoom = MathUtils.clamp(zoom * 1.35f, MIN_ZOOM, MAX_ZOOM); camera.zoom = zoom; camera.update(); return true; }
        for (int i = 0; i < 5; i++) if (mapRows[i].contains(hx, hy)) { loadSource(MAP_IDS[i]); return true; }
        for (int i = 0; i < 4; i++) if (cityRows[i].contains(hx, hy)) { fetchCity(i); return true; }
        for (int i = 0; i < 4; i++) if (togRows[i].contains(hx, hy)) {
            if (i == 0) trafficOn = !trafficOn; else if (i == 1) labels = !labels; else if (i == 2) grid = !grid; else heads = !heads;
            return true;
        }
        if (cycTheme.contains(hx, hy)) { themeIdx = (themeIdx + 1) % THEMES.length; return true; }
        if (actWarm.contains(hx, hy)) { engine.runTicks(PREWARM_TICKS); toast("Warmed +30 sim-seconds"); return true; }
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

    // ---------------- map sources ----------------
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

    // ---------------- export ----------------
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

    // ---------------- lifecycle ----------------
    @Override public void show() { Gdx.input.setInputProcessor(this); }
    @Override public void resize(int width, int height) { worldVp.update(width, height, false); hudVp.update(width, height, true); }
    @Override public void pause() { }
    @Override public void resume() { }
    @Override public void hide() { }
    @Override public void dispose() { engine.stop(); shapes.dispose(); batch.dispose(); font.dispose(); carTex.dispose(); }
}
