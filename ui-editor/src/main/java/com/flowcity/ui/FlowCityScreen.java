package com.flowcity.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.HdpiUtils;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.graphics.PixmapIO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.core.JsonGenerator;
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

/**
 * FlowCity screen — rebuilt for robustness.
 *
 * Invariants (do not break):
 *  - Roads are ALWAYS drawn from engine.currentGraph(), never from snapshot edge lists.
 *  - The UI graph reference is refreshed whenever currentGraph() returns a new object;
 *    camera refits only when mapId changes. No dirty flags, no races.
 *  - Mouse input NEVER writes camera.position. Only zoom scalar (wheel) and keyboard.
 *  - HUD uses its own fixed viewport (logical 1920x1080); hit-rects live in that space.
 */
public class FlowCityScreen extends InputAdapter implements Screen {

    // ---- palette (Night Aerial) ----
    private static final Color BG = new Color(0x070a10ff);
    private static final Color ROAD = new Color(0x212b37ff);
    private static final Color CASING = new Color(0x33404fff);
    private static final Color FREE = new Color(0xa3e635ff);
    private static final Color BUSY = new Color(0xf59e0bff);
    private static final Color JAM = new Color(0xff3b5cff);
    private static final Color ACCENT = new Color(0x22d3eeff);
    private static final Color SHOCK = new Color(0xd946efff);
    private static final Color PARKED_C = new Color(0x3b82f6ff);
    private static final Color PANEL = new Color(0x0f1620e6);
    private static final Color TEXT = new Color(0xe9e3d7ff);
    private static final Color DIM = new Color(0x8ea4baff);

    private static final float[] LOD_STOPS = {0.02f, 0.10f, 0.32f, 1.20f};
    private static final double DT = 1.0 / 30.0;
    private static final float MIN_ZOOM = 0.02f, MAX_ZOOM = 50f;

    // ---- engine / world ----
    private final SimulationEngineImpl engine;
    private RoadGraph graph;
    private final Map<String, EdgeData> edges = new HashMap<>();
    private final Map<String, Node> nodes = new HashMap<>();
    private final List<Shock> shocks = new ArrayList<>();
    private long lastJournalTick = 0;
    private double tickAccumulator = 0;
    private String drawNodeA = null;
    private String inspectId = null;
    private boolean inspectIsEdge = false;
    private String toast = "";
    private long toastUntilMs = 0;
    private boolean exportPngRequested = false;
    private String tool = "SELECT";
    private final Vector2 mouseScreen = new Vector2(-1, -1);

    private static final class EdgeData {
        final Edge edge; final float[] cum;
        EdgeData(Edge e) {
            edge = e;
            List<Point> p = e.polyline();
            cum = new float[p.size()];
            for (int i = 1; i < p.size(); i++)
                cum[i] = cum[i - 1] + (float) Math.hypot(p.get(i).x() - p.get(i - 1).x(), p.get(i).y() - p.get(i - 1).y());
        }
        float length() { return cum[cum.length - 1]; }
    }

    private static final class Shock {
        final float x, y, avg; final double t0;
        Shock(float x, float y, double t0, float avg) { this.x = x; this.y = y; this.t0 = t0; this.avg = avg; }
    }

    // ---- cameras / viewports ----
    private final OrthographicCamera camera = new OrthographicCamera();
    private final OrthographicCamera hudCam = new OrthographicCamera();
    private final Matrix4 hudMatrix = new Matrix4();
    private final com.badlogic.gdx.utils.viewport.FitViewport worldVp =
        new com.badlogic.gdx.utils.viewport.FitViewport(1920, 1080, camera);
    private final com.badlogic.gdx.utils.viewport.FitViewport hudVp =
        new com.badlogic.gdx.utils.viewport.FitViewport(1920, 1080, hudCam);
    private float zoom = 1f;

    // ---- gfx ----
    private final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private Texture carTex;
    private final Color tmp = new Color();
    private final Vector2 tmpV = new Vector2();
    private final ObjectMapper json = new ObjectMapper();

    // ---- HUD hit rects (logical 1920x1080) ----
    private final Rectangle btnBraess = new Rectangle(), btnOsm = new Rectangle(),
        btnPause = new Rectangle(), btnPng = new Rectangle(), btnJson = new Rectangle();

    public FlowCityScreen() {
        graph = new RoadGraphLoader().load("braess");
        engine = new SimulationEngineImpl(graph, RunMode.REFERENCE, SignalMode.FIXED_TIME, 42L);
        engine.start();
        rebuildIndexes(graph);
        hudCam.position.set(960, 540, 0);
        hudCam.update();
        fitView(graph);

        Pixmap pm = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pm.setColor(Color.WHITE); pm.fill();
        carTex = new Texture(pm); pm.dispose();
        font.getData().setScale(1.4f);

        SimpleModule m = new SimpleModule();
        m.addSerializer(LatencySpec.class, new JsonSerializer<LatencySpec>() {
            @Override public void serialize(LatencySpec s, JsonGenerator g, SerializerProvider p) throws java.io.IOException {
                g.writeStartObject();
                if (s instanceof LatencySpec.Constant c) { g.writeStringField("type", "Constant"); g.writeNumberField("t0Min", c.t0Min()); }
                else if (s instanceof LatencySpec.Linear l) { g.writeStringField("type", "Linear"); g.writeNumberField("divisor", l.divisor()); }
                else if (s instanceof LatencySpec.Bpr b) { g.writeStringField("type", "Bpr"); g.writeNumberField("t0Min", b.t0Min()); g.writeNumberField("capacityVph", b.capacityVph()); }
                g.writeEndObject();
            }
        });
        json.registerModule(m);
        json.enable(SerializationFeature.INDENT_OUTPUT);
        Gdx.input.setInputProcessor(this);
    }

    // ================= graph sync (race-free) =================
    private void syncGraph() {
        RoadGraph cg = engine.currentGraph();
        if (cg == null || cg == graph) return;
        boolean mapChanged = !cg.mapId().equals(graph.mapId());
        graph = cg;
        rebuildIndexes(graph);
        if (mapChanged) { fitView(graph); shocks.clear(); drawNodeA = null; inspectId = null; }
        if (graph.odPairs().isEmpty()) toast("WARNING: map has no OD pairs - no traffic will spawn");
    }

    private void rebuildIndexes(RoadGraph g) {
        edges.clear(); nodes.clear();
        for (Edge e : g.edges()) edges.put(e.id(), new EdgeData(e));
        for (Node n : g.nodes()) nodes.put(n.id(), n);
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

    static float fitZoom(float gw, float gh, float vw, float vh) {
        return Math.max(gw / vw, gh / vh) * 1.15f;
    }

    // ================= LOD helpers =================
    private static float smoothstep(float t) { t = MathUtils.clamp(t, 0f, 1f); return t * t * (3f - 2f * t); }

    private static float[] lodWeights(float ppm) {
        float[] w = new float[4];
        if (ppm <= LOD_STOPS[0]) { w[0] = 1; return w; }
        if (ppm >= LOD_STOPS[3]) { w[3] = 1; return w; }
        for (int i = 0; i < 3; i++) {
            if (ppm >= LOD_STOPS[i] && ppm < LOD_STOPS[i + 1]) {
                float t = smoothstep((ppm - LOD_STOPS[i]) / (LOD_STOPS[i + 1] - LOD_STOPS[i]));
                w[i] = 1 - t; w[i + 1] = t; return w;
            }
        }
        w[3] = 1; return w;
    }

    // ================= render =================
    @Override public void render(float delta) {
        worldVp.apply(false);
        Gdx.gl.glClearColor(BG.r, BG.g, BG.b, 1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        boolean paused = engine.settings().paused();
        tickAccumulator += delta * (paused ? 1.0 : engine.settings().timeScale());
        int n = (int) (tickAccumulator / DT);
        if (n > 0) {
            n = Math.min(n, 5);
            engine.runTicks(n);
            tickAccumulator -= n * DT;
        }
        syncGraph();
        WorldSnapshot snap = engine.latest();
        float alpha = paused ? 1f : MathUtils.clamp((float) (tickAccumulator / DT), 0f, 1f);

        for (JournalEvent e : engine.journalSince(lastJournalTick)) {
            if (e instanceof JournalEvent.ShockwaveStarted s)
                shocks.add(new Shock((float) s.x(), (float) s.y(), s.simTime(), (float) s.avgEdgeLenM()));
        }
        lastJournalTick = snap.tick() + 1;
        shocks.removeIf(s -> snap.simTime() - s.t0 > 6.5);

        Map<String, EdgeSnap> es = new HashMap<>();
        for (EdgeSnap e : snap.edges()) es.put(e.id(), e);

        // ---- world: roads (always from graph) ----
        shapes.setProjectionMatrix(camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (EdgeData d : edges.values()) {
            EdgeSnap s = es.get(d.edge.id());
            EdgeState st = s == null ? EdgeState.OPEN : s.state();
            if (st == EdgeState.REMOVED) tmp.set(CASING).mul(1, 1, 1, 0.35f);
            else if (st == EdgeState.CLOSING) tmp.set(BUSY);
            else {
                float t = s == null ? 0f : MathUtils.clamp((float) (s.flowVph() / 4000.0), 0f, 1f);
                if (t < 0.5f) tmp.set(FREE).lerp(BUSY, t * 2); else tmp.set(BUSY).lerp(JAM, (t - 0.5f) * 2);
            }
            float w = st == EdgeState.REMOVED ? 1.5f : Math.max(3f, d.edge.lanes() * 2.4f);
            List<Point> p = d.edge.polyline();
            shapes.setColor(tmp);
            for (int i = 0; i < p.size() - 1; i++)
                shapes.rectLine((float) p.get(i).x(), (float) p.get(i).y(), (float) p.get(i + 1).x(), (float) p.get(i + 1).y(), w);
        }
        for (Node nd : nodes.values()) {
            shapes.setColor(ROAD);
            shapes.circle((float) nd.x(), (float) nd.y(), 10f);
            if (nd.signalised()) { shapes.setColor(BUSY); shapes.circle((float) nd.x(), (float) nd.y(), 4f); }
        }
        if (drawNodeA != null && nodes.containsKey(drawNodeA) && mouseScreen.x >= 0) {
            Node a = nodes.get(drawNodeA);
            worldVp.unproject(tmpV.set(mouseScreen));
            shapes.setColor(FREE);
            shapes.rectLine((float) a.x(), (float) a.y(), tmpV.x, tmpV.y, 2f);
        }
        shapes.end();

        // ---- shockwave rings ----
        shapes.begin(ShapeRenderer.ShapeType.Line);
        for (Shock s : shocks) {
            double age = snap.simTime() - s.t0;
            float r = (float) (age / 0.3) * s.avg;
            float fade = MathUtils.clamp(1f - (float) (age / 6.5), 0f, 1f);
            tmp.set(SHOCK).mul(1, 1, 1, fade * 0.8f);
            shapes.setColor(tmp);
            shapes.circle(s.x, s.y, Math.max(1f, r));
        }
        shapes.end();

        // ---- cars ----
        float ppm = Gdx.graphics.getWidth() / (1920f * zoom);
        float[] w = lodWeights(ppm);
        float carPx = 2.5f + 6f * (w[2] + w[3]);
        float sizeW = carPx / Math.max(ppm, 1e-4f);
        batch.setProjectionMatrix(camera.combined);
        batch.begin();
        for (CarSnap c : snap.cars()) {
            if (c.state() == CarState.PARKED) {
                Node nd = nodes.get(c.parkedNodeId());
                if (nd == null) continue;
                float x = (float) nd.x() + 24 + (c.parkSlot() % 8) * 9;
                float y = (float) nd.y() + 24 + (c.parkSlot() / 8) * 9;
                batch.setColor(PARKED_C);
                batch.draw(carTex, x - sizeW / 2, y - sizeW / 4, sizeW, sizeW / 2);
                continue;
            }
            EdgeData d = edges.get(c.edgeId());
            if (d == null) continue;
            float pos = MathUtils.clamp((float) (c.prevPosM() + (c.posM() - c.prevPosM()) * alpha), 0f, d.length());
            List<Point> p = d.edge.polyline();
            int i = 0;
            while (i < d.cum.length - 2 && d.cum[i + 1] < pos) i++;
            float seg = Math.max(1e-6f, d.cum[i + 1] - d.cum[i]);
            float t = MathUtils.clamp((pos - d.cum[i]) / seg, 0f, 1f);
            float ang = (float) Math.atan2(p.get(i + 1).y() - p.get(i).y(), p.get(i + 1).x() - p.get(i).x());
            float off = (c.lane() - (d.edge.lanes() - 1) / 2f) * 3.3f;
            float x = (float) (p.get(i).x() + (p.get(i + 1).x() - p.get(i).x()) * t) - (float) Math.sin(ang) * off;
            float y = (float) (p.get(i).y() + (p.get(i + 1).y() - p.get(i).y()) * t) + (float) Math.cos(ang) * off;
            if (c.flashTicks() > 0) tmp.set(SHOCK);
            else if (c.state() == CarState.STRANDED) tmp.set(BUSY);
            else {
                float ratio = MathUtils.clamp((float) (c.speedMps() / (d.edge.kph() / 3.6)), 0f, 1f);
                tmp.set(JAM).lerp(FREE, ratio);
            }
            batch.setColor(tmp);
            batch.draw(carTex, x - sizeW / 2, y - sizeW / 4, sizeW / 2, sizeW / 4, sizeW, sizeW / 2, 1, 1,
                (float) Math.toDegrees(ang), 0, 0, 1, 1, false, false);
        }
        batch.end();

        // ---- HUD ----
        hudVp.apply();
        drawHud(snap, ppm, w);
        if (exportPngRequested) { exportPngRequested = false; savePng(); }
    }

    private void drawHud(WorldSnapshot snap, float ppm, float[] w) {
        shapes.setProjectionMatrix(hudCam.combined);
        batch.setProjectionMatrix(hudCam.combined);

        Metrics m = snap.metrics();
        float bw = 150, bh = 32, by = 1080 - 39;
        btnJson.set(1910 - bw, by, bw, bh);
        btnPng.set(btnJson.x - bw - 8, by, bw, bh);
        btnPause.set(btnPng.x - bw - 8, by, bw, bh);
        btnOsm.set(btnPause.x - bw - 8, by, bw, bh);
        btnBraess.set(btnOsm.x - bw - 8, by, bw, bh);

        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(PANEL);
        shapes.rect(0, 1080 - 46, 1920, 46);      // top bar
        shapes.rect(0, 1080 - 100, 900, 54);      // info strip under top bar
        shapes.rect(0, 0, 1920, 30);              // bottom bar
        shapes.setColor(CASING);
        for (Rectangle r : new Rectangle[]{btnBraess, btnOsm, btnPause, btnPng, btnJson}) shapes.rect(r.x, r.y, r.width, r.height);
        if (inspectId != null) { shapes.setColor(PANEL); shapes.rect(10, 40, 620, 160); }
        shapes.end();

        batch.begin();
        font.setColor(TEXT);
        font.draw(batch, String.format("FlowCity  |  %s  |  tick %d  |  cars %d  |  commute %s min  |  thru %.0f/h  |  aborts %d%s",
            graph.name(), snap.tick(), m.activeCars(),
            Double.isNaN(m.measuredCommuteMin()) ? "--" : String.format("%.1f", m.measuredCommuteMin()),
            m.throughputVph(), m.abortsTotal(), engine.settings().paused() ? "  |  PAUSED" : ""), 12, 1080 - 16);
        font.draw(batch, "Braess", btnBraess.x + 12, btnBraess.y + 22);
        font.draw(batch, "OSM Map", btnOsm.x + 12, btnOsm.y + 22);
        font.draw(batch, engine.settings().paused() ? "Resume" : "Pause", btnPause.x + 12, btnPause.y + 22);
        font.draw(batch, "Export PNG", btnPng.x + 8, btnPng.y + 22);
        font.draw(batch, "Export JSON", btnJson.x + 6, btnJson.y + 22);
        font.setColor(ACCENT);
        font.draw(batch, "Tool: " + tool + "   V select / D draw / B bulldoze", 12, 1080 - 64);
        font.setColor(DIM);
        font.draw(batch, String.format("demand %.0f/h   od %d   scale %.2fx   zoom %.3f   LOD %.0f%%   graph v%d",
            engine.settings().demandVph(), graph.odPairs().size(), engine.settings().timeScale(),
            zoom, (w[2] + w[3]) * 100, snap.graphVersion()), 12, 1080 - 88);
        font.draw(batch, "WASD pan   +/- zoom   F fit   Space pause   L OSM   K Braess   [ ] speed   9 0 demand", 12, 20);
        if (graph.attribution() != null && graph.attribution().contains("OpenStreetMap"))
            font.draw(batch, "(c) OpenStreetMap contributors", 1560, 20);
        if (inspectId != null) {
            font.setColor(TEXT);
            float ly = 185;
            for (String line : inspectorLines(snap)) { font.draw(batch, line, 20, ly); ly -= 24; }
        }
        if (System.currentTimeMillis() < toastUntilMs) {
            font.setColor(ACCENT);
            font.draw(batch, toast, 960, 1080 - 64);
        }
        batch.end();
    }

    private List<String> inspectorLines(WorldSnapshot snap) {
        List<String> out = new ArrayList<>();
        if (inspectIsEdge) {
            EdgeData d = edges.get(inspectId);
            if (d == null) { inspectId = null; return out; }
            out.add("EDGE " + d.edge.name() + "  [" + inspectId + "]");
            for (EdgeSnap s : snap.edges()) if (s.id().equals(inspectId)) {
                out.add(String.format("state %s   flow %.0f/h   cars %d/%d", s.state(), s.flowVph(), s.count(), s.jamCount()));
                out.add(String.format("mean %.1f km/h   latency %.2f min", s.meanSpeedMps() * 3.6, s.latencyMin()));
            }
            out.add(String.format("%d lanes  %d km/h  %.0f m", d.edge.lanes(), (int) d.edge.kph(), d.edge.lengthM()));
        } else {
            for (CarSnap c : snap.cars()) if (String.valueOf(c.id()).equals(inspectId)) {
                out.add("CAR #" + c.id() + "  " + c.state());
                out.add(String.format("edge %s  lane %d  %.1f km/h", c.edgeId(), c.lane(), c.speedMps() * 3.6));
                out.add(String.format("route %d  hop %d  flash %d", c.routeIdx(), c.hop(), c.flashTicks()));
            }
            if (out.isEmpty()) out.add("CAR #" + inspectId + " (completed or parked)");
        }
        return out;
    }

    // ================= input =================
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
            case Input.Keys.L -> loadOsm();
            case Input.Keys.K -> engine.submit(new Command.LoadMap(new RoadGraphLoader().load("braess")));
            case Input.Keys.LEFT_BRACKET -> engine.submit(new Command.SetTimeScale(Math.max(0.25, engine.settings().timeScale() / 2)));
            case Input.Keys.RIGHT_BRACKET -> engine.submit(new Command.SetTimeScale(Math.min(16, engine.settings().timeScale() * 2)));
            case Input.Keys.NUM_9 -> engine.submit(new Command.SetDemand(Math.max(400, engine.settings().demandVph() - 500)));
            case Input.Keys.NUM_0 -> engine.submit(new Command.SetDemand(Math.min(8000, engine.settings().demandVph() + 500)));
            case Input.Keys.ESCAPE -> { inspectId = null; drawNodeA = null; }
            default -> { return false; }
        }
        camera.zoom = zoom;
        camera.update();
        return true;
    }

    @Override public boolean mouseMoved(int screenX, int screenY) { mouseScreen.set(screenX, screenY); return false; }

    @Override public boolean scrolled(float amountX, float amountY) {
        zoom = MathUtils.clamp(zoom * (amountY > 0 ? 1.15f : 1 / 1.15f), MIN_ZOOM, MAX_ZOOM);
        camera.zoom = zoom; camera.update();
        return true;
    }

    @Override public boolean touchDown(int screenX, int screenY, int pointer, int button) {
        hudVp.unproject(tmpV.set(screenX, screenY));
        float hx = tmpV.x, hy = tmpV.y;
        if (btnBraess.contains(hx, hy)) { engine.submit(new Command.LoadMap(new RoadGraphLoader().load("braess"))); return true; }
        if (btnOsm.contains(hx, hy)) { loadOsm(); return true; }
        if (btnPause.contains(hx, hy)) { engine.submit(engine.settings().paused() ? new Command.Resume() : new Command.Pause()); return true; }
        if (btnPng.contains(hx, hy)) { exportPngRequested = true; return true; }
        if (btnJson.contains(hx, hy)) { exportJson(); return true; }
        if (hy < 30 || hy > 1080 - 46) return true; // bars are not pickable world

        worldVp.unproject(tmpV.set(screenX, screenY));
        float wx = tmpV.x, wy = tmpV.y;
        switch (tool) {
            case "DRAW" -> {
                String nd = nearestNode(wx, wy, 40f);
                if (nd == null) { toast("Draw: click a junction node"); return true; }
                if (drawNodeA == null) { drawNodeA = nd; toast("Draw: origin " + nd + " — click second node"); }
                else {
                    if (!nd.equals(drawNodeA)) engine.submit(new Command.AddRoad(drawNodeA, nd, 2, 70.0, new LatencySpec.Linear(380.0)));
                    drawNodeA = null;
                }
            }
            case "BULLDOZE" -> {
                String e = nearestEdge(wx, wy, 30f);
                if (e != null) { engine.submit(new Command.RemoveRoad(e)); toast("Draining + removing " + e); }
                else toast("Bulldoze: click a road");
            }
            default -> {
                String e = nearestEdge(wx, wy, 30f);
                if (e != null) { inspectId = e; inspectIsEdge = true; return true; }
                String nd = nearestNode(wx, wy, 40f);
                if (nd != null) { inspectId = nd; inspectIsEdge = false; return true; }
                for (CarSnap c : engine.latest().cars()) {
                    EdgeData d = edges.get(c.edgeId());
                    if (d == null) continue;
                    float[] xy = pointAt(d, (float) c.posM());
                    if (Math.hypot(xy[0] - wx, xy[1] - wy) < 20f) { inspectId = String.valueOf(c.id()); inspectIsEdge = false; return true; }
                }
                inspectId = null;
            }
        }
        return true;
    }

    private float[] pointAt(EdgeData d, float pos) {
        List<Point> p = d.edge.polyline();
        int i = 0;
        while (i < d.cum.length - 2 && d.cum[i + 1] < pos) i++;
        float t = MathUtils.clamp((pos - d.cum[i]) / Math.max(1e-6f, d.cum[i + 1] - d.cum[i]), 0f, 1f);
        return new float[]{(float) (p.get(i).x() + (p.get(i + 1).x() - p.get(i).x()) * t),
                           (float) (p.get(i).y() + (p.get(i + 1).y() - p.get(i).y()) * t)};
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
            List<Point> p = d.edge.polyline();
            for (int i = 0; i < p.size() - 1; i++) {
                double dist = segDist(x, y, p.get(i).x(), p.get(i).y(), p.get(i + 1).x(), p.get(i + 1).y());
                if (dist < bd) { bd = dist; best = d.edge.id(); }
            }
        }
        return best;
    }

    private static double segDist(float px, float py, double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        double t = l2 == 0 ? 0 : MathUtils.clamp((float) (((px - ax) * dx + (py - ay) * dy) / l2), 0f, 1f);
        return Math.hypot(px - (ax + dx * t), py - (ay + dy * t));
    }

    // ================= maps / export =================
    private void loadOsm() {
        try (InputStream is = getClass().getResourceAsStream("/maps/riverside.json")) {
            if (is == null) { toast("Missing /maps/riverside.json"); return; }
            Path run = Paths.get("run"); Files.createDirectories(run);
            Path f = run.resolve("riverside-load.json");
            Files.copy(is, f, StandardCopyOption.REPLACE_EXISTING);
            engine.submit(new MapLoader().load(f));
            toast("Loading OSM riverside...");
        } catch (Exception e) {
            Gdx.app.error("OSM", "load failed", e);
            toast("OSM load failed: " + e.getMessage());
        }
    }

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
            doc.put("graph", graph);
            doc.put("metrics", engine.latest().metrics());
            doc.put("settings", engine.settings());
            json.writeValue(out.toFile(), doc);
            toast("Saved " + out);
        } catch (Exception e) { Gdx.app.error("JSON", "export failed", e); toast("JSON export failed"); }
    }

    private void toast(String msg) { toast = msg; toastUntilMs = System.currentTimeMillis() + 3500; }

    // ================= lifecycle =================
    @Override public void show() { Gdx.input.setInputProcessor(this); }
    @Override public void resize(int width, int height) { worldVp.update(width, height, false); hudVp.update(width, height, true); }
    @Override public void pause() {}
    @Override public void resume() {}
    @Override public void hide() {}
    @Override public void dispose() { engine.stop(); shapes.dispose(); batch.dispose(); font.dispose(); carTex.dispose(); }

    // ================= test accessors =================
    void testDrawHud(WorldSnapshot snap, float ppm, float[] w) {
        drawHud(snap, ppm, w);
    }

    Matrix4 getBatchProjectionMatrix() {
        return batch.getProjectionMatrix().cpy();
    }

    Matrix4 getShapeProjectionMatrix() {
        return shapes.getProjectionMatrix().cpy();
    }

    Matrix4 getHudCamCombined() {
        return hudCam.combined.cpy();
    }

    // ================= Inner types =================

    private enum EditorTool {
        SELECT, DRAW, BULLDOZE, HOTSPOT
    }
}
