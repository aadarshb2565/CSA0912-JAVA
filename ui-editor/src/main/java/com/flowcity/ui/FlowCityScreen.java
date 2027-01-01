package com.flowcity.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.FitViewport;
import com.badlogic.gdx.utils.viewport.Viewport;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.HdpiUtils;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.Vector3;
import com.flowcity.analysis.DemandSweep;
import com.flowcity.analysis.ParadoxHunter;
import com.flowcity.contract.CarState;
import com.flowcity.contract.Command;
import com.flowcity.contract.EdgeSnap;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.JournalEvent;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.Node;
import com.flowcity.contract.RoadGraph;
import com.flowcity.contract.SimulationEngine;
import com.flowcity.contract.WorldSnapshot;
import com.flowcity.headless.RoadGraphLoader;
import com.flowcity.osm.MapLoader;
import com.flowcity.sim.SimulationEngineImpl;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;

import java.io.StringWriter;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Main game screen for FlowCity with panels and replay system (SPEC section 8).
 *
 * <p>Rendering contract:
 * <ul>
 *   <li>Orthographic camera, world units in metres. Pan (drag), zoom (scroll),
 *       F = fit. Zoom range 0.012-4.2 px/m.</li>
 *   <li>Static layer (ShapeRenderer): roads/nodes/labels.</li>
 *   <li>Dynamic layer (SpriteBatch): oriented car quads, interpolated
 *       prevPos→pos between ticks.</li>
 *   <li>LOD ladder with smoothstep crossfade on log zoom (stops
 *       0.02/0.10/0.32/1.20).</li>
 *   <li>Overlays: Inspector Drawer, Demand-Sweep Chart, Paradox Hunter,
 *       Event Journal, Replay Scrubber.</li>
 * </ul>
 *
 * <p>Threading: engine runs on its own thread; UI reads {@link
 * SimulationEngine#latest()} each render frame. All input submits {@link
 * Command}s; the UI never touches engine internals directly.
 */
public class FlowCityScreen extends InputAdapter implements Screen {

    // ---- Camera / viewport ----
    private final OrthographicCamera camera = new OrthographicCamera();
    private final Viewport viewport = new FitViewport(1920, 1080, camera);
    private final Matrix4 hudMatrix = new Matrix4();
    private float cameraZoom = 1.0f; // px/m multiplier
    private final float MIN_ZOOM = 0.02f;
    private final float MAX_ZOOM = 50.0f;

    // ---- Rendering resources ----
    private final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private Texture carTexture;
    private BitmapFont font;

    // ---- Engine integration ----
    private final SimulationEngineImpl engine;
    private final AtomicReference<WorldSnapshot> latestSnapshot = new AtomicReference<>();
    private RoadGraph graph;
    private boolean staticDirty = false; // set true when graph/topology changes
    private final Map<String, float[]> edgeCum = new HashMap<>();
    private final Color carColor = new Color();

    // ---- LOD ----
    private static final float[] LOD_STOPS = {0.02f, 0.10f, 0.32f, 1.20f};
    private int currentLod = 3;

    // Sim tick period: 1/30 second per SPEC section 4.
    private static final double DT = 1.0 / 30.0;

    // ---- Input / editor ----
    private EditorTool activeTool = EditorTool.SELECT;
    private String drawNodeA = null;

    // ---- Inspector Drawer ----
    private boolean inspectorVisible = false;
    private String inspectorTargetId = null; // edge id or car id
    private boolean inspectorIsEdge = true;

    // ---- Demand-Sweep Chart ----
    private boolean sweepChartVisible = false;
    private DemandSweep.SweepResult sweepResult = null;
    private String sweepCandidateEdge = "VW";

    // ---- Paradox Hunter ----
    private boolean hunterVisible = false;
    private List<ParadoxHunter.HunterResult> hunterResults = null;

    // ---- Event Journal ----
    private boolean journalVisible = false;
    private long lastJournalTick = 0;
    private List<JournalEvent> journalEvents = new ArrayList<>();

    // ---- Replay System ----
    private final FrameRecorder frameRecorder = new FrameRecorder();
    private final ReplayScrubber replayScrubber;
    private double lastRenderTime = 0.0;
    private double tickAccumulator = 0.0; // sim seconds pending, for tick advancement
    private boolean replayMode = false;

    // ---- Export buttons (hit-test rects) ----
    private final Rectangle exportPngBtn = new Rectangle();
    private final Rectangle exportJsonBtn = new Rectangle();

    // ---- Palette selector (hit-test rect) ----
    private final Rectangle paletteBtn = new Rectangle();

    // ---- Verify (top hunter result) ----
    private final Rectangle verifyBtn = new Rectangle();
    private String verifyEdgeId = null;
    private double verifyPredicted = Double.NaN;
    private double verifyMeasured = Double.NaN;
    private boolean verifyDone = false;
    private boolean verifyRunning = false;

    // ---- Export tools ----
    private boolean exportToast = false;
    private String exportToastMessage = "";
    private long exportToastTime = 0L;
    private final ObjectMapper jsonMapper;

    // ---- Map import (OSM) ----
    private final MapLoader mapLoader = new MapLoader();
    private final Rectangle loadMapBtn = new Rectangle();
    private boolean osmMapLoaded = false;
    private boolean loadMapToast = false;
    private String loadMapToastMessage = "";
    private long loadMapToastTime = 0L;

    // ---- Palette ----
    private Palette currentPalette = Palette.NIGHT_AERIAL;

    // UI layout constants
    private static final float PANEL_WIDTH = 320f;
    private static final float PANEL_HEADER_H = 24f;
    private static final float PANEL_ROW_H = 18f;
    private static final float SCRUBBER_H = 28f;

    public FlowCityScreen() {
        RoadGraphLoader loader = new RoadGraphLoader();
        this.graph = loader.load("braess");
        this.engine = new SimulationEngineImpl(
            graph,
            com.flowcity.contract.RunMode.REFERENCE,
            com.flowcity.contract.SignalMode.FIXED_TIME,
            42L
        );
        engine.start();

        // Configure Jackson ObjectMapper for snapshot export.
        // LatencySpec is a sealed interface, so we serialize it with a
        // custom module that emits a {type, ...} object.
        SimpleModule latencyModule = new SimpleModule();
        latencyModule.addSerializer(com.flowcity.contract.LatencySpec.class,
            new JsonSerializer<com.flowcity.contract.LatencySpec>() {
                @Override
                public void serialize(com.flowcity.contract.LatencySpec spec,
                                      JsonGenerator gen,
                                      SerializerProvider provider)
                        throws java.io.IOException {
                    gen.writeStartObject();
                    if (spec instanceof com.flowcity.contract.LatencySpec.Constant c) {
                        gen.writeStringField("type", "Constant");
                        gen.writeNumberField("t0Min", c.t0Min());
                    } else if (spec instanceof com.flowcity.contract.LatencySpec.Linear l) {
                        gen.writeStringField("type", "Linear");
                        gen.writeNumberField("divisor", l.divisor());
                    } else if (spec instanceof com.flowcity.contract.LatencySpec.Bpr b) {
                        gen.writeStringField("type", "Bpr");
                        gen.writeNumberField("t0Min", b.t0Min());
                        gen.writeNumberField("capacityVph", b.capacityVph());
                    }
                    gen.writeEndObject();
                }
            });
        jsonMapper = new ObjectMapper();
        jsonMapper.registerModule(latencyModule);
        jsonMapper.enable(SerializationFeature.INDENT_OUTPUT);

        // Create 1x1 white texture for car rendering
        Pixmap pm = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pm.setColor(Color.WHITE);
        pm.fill();
        carTexture = new Texture(pm);
        pm.dispose();

        // Simple bitmap font for UI text
        font = new BitmapFont();

        this.replayScrubber = new ReplayScrubber(frameRecorder, graph);

        fitView(graph);
        buildEdgeCum(graph);

        Gdx.input.setInputProcessor(this);
    }

    // ===================== LOD =====================

    private int lodLevel(float zoomPxPerMeter) {
        if (zoomPxPerMeter < LOD_STOPS[0]) return 0;
        if (zoomPxPerMeter < LOD_STOPS[1]) return 1;
        if (zoomPxPerMeter < LOD_STOPS[2]) return 2;
        return 3;
    }

    private float lodCrossfade(float zoomPxPerMeter, int level) {
        if (level < 0 || level >= LOD_STOPS.length - 1) return 0f;
        float a = LOD_STOPS[level];
        float b = LOD_STOPS[level + 1];
        if (zoomPxPerMeter <= a) return 0f;
        if (zoomPxPerMeter >= b) return 1f;
        float t = (zoomPxPerMeter - a) / (b - a);
        return smoothstep(t);
    }

    private static float smoothstep(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    private float[] lodWeights(float zoomPxPerMeter) {
        float[] w = new float[4];
        int level = lodLevel(zoomPxPerMeter);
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

    // ===================== Render =====================

    @Override
    public void render(float delta) {
        viewport.apply(false);

        Gdx.gl.glClearColor(currentPalette.bg.r, currentPalette.bg.g,
            currentPalette.bg.b, currentPalette.bg.a);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        WorldSnapshot snap = engine.latest();
        if (snap == null) return;
        latestSnapshot.set(snap);

        // Advance simulation ticks (REFERENCE mode: caller drives ticks).
        // Accumulate render delta time and run one tick per DT interval.
        if (!replayMode) {
            tickAccumulator += delta * engine.settings().timeScale();
            int ticksToRun = (int) (tickAccumulator / DT);
            if (ticksToRun > 0) {
                engine.runTicks(Math.min(ticksToRun, 5)); // cap to avoid spiral
                tickAccumulator -= Math.min(ticksToRun, 5) * DT;
                snap = engine.latest(); // refresh snapshot after ticks
                latestSnapshot.set(snap);
            }
            // If a new map was loaded, reframe camera and update graph ref.
            if (staticDirty) {
                graph = engine.currentGraph();
                fitView(graph);
                buildEdgeCum(graph);
                replayScrubber.setGraph(graph);
                staticDirty = false;
            }
        }

        // Update frame recorder (10 Hz, keyed on simTime not wall-clock)
        double now = System.nanoTime() / 1_000_000_000.0;
        double deltaSec = lastRenderTime == 0.0 ? 0.0 : (now - lastRenderTime);
        lastRenderTime = now;

        if (!replayMode || !replayScrubber.isScrubbing()) {
            frameRecorder.update(snap, graph, snap.simTime(), deltaSec);
        }

        // ---- Static layer ----
        shapes.setProjectionMatrix(camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        renderStaticLayer(shapes, graph, snap);
        shapes.end();

        // ---- Dynamic layer ----
        batch.setProjectionMatrix(camera.combined);
        batch.begin();

        ReplayFrame scrubFrame = replayMode ? replayScrubber.getScrubFrame() : null;
        if (scrubFrame != null) {
            renderReplayCars(batch, scrubFrame);
        } else if (!replayMode) {
            renderCars(batch, snap, graph);
        }
        batch.end();

        currentLod = lodLevel(cameraZoom);

        // ---- Overlay panels (drawn after world, in screen space) ----
        drawUIOverlays(snap);
    }

    private void renderStaticLayer(ShapeRenderer shapes, RoadGraph graph, WorldSnapshot snap) {
        for (EdgeSnap es : snap.edges()) {
            com.flowcity.contract.Edge edge = findEdge(graph, es.id());
            if (edge == null) continue;

            Color c;
            if (es.state() == EdgeState.REMOVED) {
                c = new Color(currentPalette.casing.r, currentPalette.casing.g,
                    currentPalette.casing.b, 0.3f); // faint ghost
            } else if (es.state() == EdgeState.CLOSING) {
                c = new Color(1.0f, 0.65f, 0.0f, 0.8f); // amber warning
            } else {
                // Flow-based color ramp: free -> busy -> jam (palette driven)
                float t = MathUtils.clamp((float) (es.flowVph() / 4000.0), 0f, 1f);
                if (t < 0.5f) {
                    float s = t * 2f;
                    c = new Color(
                        currentPalette.free.r + (currentPalette.busy.r - currentPalette.free.r) * s,
                        currentPalette.free.g + (currentPalette.busy.g - currentPalette.free.g) * s,
                        currentPalette.free.b + (currentPalette.busy.b - currentPalette.free.b) * s,
                        1f
                    );
                } else {
                    float s = (t - 0.5f) * 2f;
                    c = new Color(
                        currentPalette.busy.r + (currentPalette.jam.r - currentPalette.busy.r) * s,
                        currentPalette.busy.g + (currentPalette.jam.g - currentPalette.busy.g) * s,
                        currentPalette.busy.b + (currentPalette.jam.b - currentPalette.busy.b) * s,
                        1f
                    );
                }
            }

            var poly = edge.polyline();
            float width = (es.state() == EdgeState.REMOVED) ? 1f : 2f;
            for (int i = 0; i < poly.size() - 1; i++) {
                var p1 = poly.get(i);
                var p2 = poly.get(i + 1);
                shapes.setColor(c);
                shapes.rectLine((float) p1.x(), (float) p1.y(),
                    (float) p2.x(), (float) p2.y(), width);
            }
        }

        for (Node node : graph.nodes()) {
            shapes.setColor(currentPalette.road);
            shapes.circle((float) node.x(), (float) node.y(), 6f);
        }
    }

    private void renderCars(SpriteBatch batch, WorldSnapshot snap, RoadGraph graph) {
        float alpha = MathUtils.clamp(Gdx.graphics.getDeltaTime() * 30f, 0f, 1f);

        for (var car : snap.cars()) {
            if (car.state() == CarState.PARKED || car.edgeId() == null) continue;

            com.flowcity.contract.Edge edge = findEdge(graph, car.edgeId());
            if (edge == null || edge.polyline().size() < 2) continue;

            float[] cum = edgeCum.get(edge.id());
            if (cum == null) continue;

            float posM = (float) (car.prevPosM() + (car.posM() - car.prevPosM()) * alpha);
            float total = cum[cum.length - 1];
            float s = MathUtils.clamp(posM, 0f, total);

            // Find segment via cumulative lengths
            int idx = 0;
            while (idx < cum.length - 1 && cum[idx + 1] < s) idx++;
            float segLen = cum[idx + 1] - cum[idx];
            float t = segLen > 0f ? (s - cum[idx]) / segLen : 0f;

            var poly = edge.polyline();
            var p1 = poly.get(idx);
            var p2 = poly.get(idx + 1);
            float x = (float) p1.x() + (float) (p2.x() - p1.x()) * t;
            float y = (float) p1.y() + (float) (p2.y() - p1.y()) * t;

            Color c;
            switch (car.state()) {
                case STRANDED -> c = Color.MAGENTA;
                case PARKED -> c = carColor.set(0.2f, 0.5f, 1.0f, 1f);
                default -> c = carColor.set(Color.WHITE);
            }
            batch.setColor(c);
            batch.draw(carTexture, x - 2f, y - 2f, 4f, 4f);
        }
    }

    private void renderReplayCars(SpriteBatch batch, ReplayFrame frame) {
        for (var cf : frame.cars()) {
            Color c = Color.WHITE;
            batch.setColor(c);
            batch.draw(carTexture, cf.x() - 2f, cf.y() - 2f, 4f, 4f);
        }
    }

    // ===================== UI Overlays =====================

    private void drawUIOverlays(WorldSnapshot snap) {
        int sw = Gdx.graphics.getWidth();
        int sh = Gdx.graphics.getHeight();

        HdpiUtils.glViewport(0, 0, Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
        hudMatrix.setToOrtho2D(0, 0, sw, sh);
        shapes.setProjectionMatrix(hudMatrix);
        batch.setProjectionMatrix(hudMatrix);

        // HUD top bar
        drawTopBar(sw, sh, snap);

        // Left rail (tools)
        drawLeftRail(sw, sh);

        // Inspector drawer (right side)
        if (inspectorVisible) {
            drawInspector(sw, sh, snap);
        }

        // Demand-Sweep Chart
        if (sweepChartVisible && sweepResult != null) {
            drawSweepChart(sw, sh, snap);
        }

        // Paradox Hunter Panel
        if (hunterVisible && hunterResults != null) {
            drawHunterPanel(sw, sh);
        }

        // Event Journal Panel
        if (journalVisible) {
            drawJournalPanel(sw, sh, snap);
        }

        // Replay scrubber bar (bottom)
        drawScrubberBar(sw, sh);

        // OSM attribution (SPEC section 8): visible whenever an OSM map is loaded
        if (osmMapLoaded) {
            drawOsmAttribution(sw, sh);
        }
    }

    private void drawTopBar(int sw, int sh, WorldSnapshot snap) {
        // Top bar background (palette driven)
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(currentPalette.bg.r, currentPalette.bg.g, currentPalette.bg.b, 0.85f);
        shapes.rect(0, sh - 35f, sw, 35f);
        shapes.setColor(currentPalette.accent.r, currentPalette.accent.g,
            currentPalette.accent.b, 0.3f);
        shapes.rectLine(0, sh - 35f, sw, sh - 35f, 1f);

        // Buttons (right aligned: Load Map, Export PNG, Export JSON)
        float btnW = 110f, btnH = 20f, gap = 8f;
        float jsonX = sw - 10f - btnW;
        float pngX = jsonX - gap - btnW;
        float loadMapX = pngX - gap - btnW;
        exportPngBtn.set(pngX, sh - 30f, btnW, btnH);
        exportJsonBtn.set(jsonX, sh - 30f, btnW, btnH);
        loadMapBtn.set(loadMapX, sh - 30f, btnW, btnH);

        shapes.setColor(0.2f, 0.22f, 0.28f, 0.9f);
        shapes.rect(loadMapBtn.x, loadMapBtn.y, loadMapBtn.width, loadMapBtn.height);
        shapes.rect(exportPngBtn.x, exportPngBtn.y, exportPngBtn.width, exportPngBtn.height);
        shapes.rect(exportJsonBtn.x, exportJsonBtn.y, exportJsonBtn.width, exportJsonBtn.height);
        shapes.setColor(currentPalette.accent.r, currentPalette.accent.g,
            currentPalette.accent.b, 0.5f);
        shapes.rectLine(loadMapBtn.x, loadMapBtn.y,
            loadMapBtn.x + loadMapBtn.width, loadMapBtn.y, 1f);
        shapes.rectLine(exportPngBtn.x, exportPngBtn.y,
            exportPngBtn.x + exportPngBtn.width, exportPngBtn.y, 1f);
        shapes.rectLine(exportJsonBtn.x, exportJsonBtn.y,
            exportJsonBtn.x + exportJsonBtn.width, exportJsonBtn.y, 1f);
        shapes.end();

        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch, "FlowCity  |  " + snap.metrics().measuredCommuteMin() + " min  |  "
            + snap.metrics().throughputVph() + " veh/h  |  Tick " + snap.tick(), 10f, sh - 25f);
        font.draw(batch, "Load Map", loadMapBtn.x + 6f, loadMapBtn.y + btnH / 2f + 6f);
        font.draw(batch, "Export PNG", exportPngBtn.x + 6f, exportPngBtn.y + btnH / 2f + 6f);
        font.draw(batch, "Export JSON", exportJsonBtn.x + 6f, exportJsonBtn.y + btnH / 2f + 6f);

        // Export toast
        if (exportToast && System.currentTimeMillis() - exportToastTime < 2500L) {
            font.setColor(currentPalette.accent);
            font.draw(batch, exportToastMessage, 10f, sh - 55f);
        } else {
            exportToast = false;
        }

        // Map import toast
        if (loadMapToast && System.currentTimeMillis() - loadMapToastTime < 2500L) {
            font.setColor(currentPalette.accent);
            font.draw(batch, loadMapToastMessage, 10f, sh - 80f);
        } else {
            loadMapToast = false;
        }
        batch.end();
    }

    private void drawLeftRail(int sw, int sh) {
        float x = 10f, y = sh - 70f;

        // Panel background + palette swatch (all in one shapes block)
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.1f, 0.12f, 0.18f, 0.85f);
        shapes.rect(0, sh - 35f - PANEL_WIDTH * 0.3f, 60f, PANEL_WIDTH * 0.3f);

        // Palette selector swatch
        paletteBtn.set(x, y - 70f, 50f, 16f);
        shapes.setColor(currentPalette.bg.r, currentPalette.bg.g, currentPalette.bg.b, 1f);
        shapes.rect(paletteBtn.x, paletteBtn.y, paletteBtn.width, paletteBtn.height);
        shapes.setColor(currentPalette.accent.r, currentPalette.accent.g,
            currentPalette.accent.b, 0.5f);
        shapes.rectLine(paletteBtn.x, paletteBtn.y, paletteBtn.x + paletteBtn.width,
            paletteBtn.y, 1f);
        shapes.end();

        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch, "Tools", x, y);
        font.draw(batch, "V Select  D Draw", x, y - 16f);
        font.draw(batch, "B Bulldoze  H Hotspot", x, y - 32f);
        font.draw(batch, "Active: " + activeTool, x, y - 48f);
        font.setColor(currentPalette.accent);
        font.draw(batch, "Palette: " + paletteName(currentPalette),
            x, paletteBtn.y + 12f);
        font.setColor(Color.WHITE);
        batch.end();
    }

    private static String paletteName(Palette p) {
        return switch (p) {
            case NIGHT_AERIAL -> "Night Aerial";
            case BLUEPRINT_CYAN -> "Blueprint Cyan";
            case THERMAL_JAM -> "Thermal Jam";
        };
    }

    private void drawInspector(int sw, int sh, WorldSnapshot snap) {
        float px = sw - PANEL_WIDTH;
        float py = sh - 60f;
        float h = 200f;

        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.12f, 0.14f, 0.2f, 0.9f);
        shapes.rect(px, py - h, PANEL_WIDTH, h);
        shapes.setColor(0.4f, 0.45f, 0.55f, 1f);
        shapes.rectLine(px, py, px + PANEL_WIDTH, py, 1f);
        shapes.end();

        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch, "Inspector: " + (inspectorIsEdge ? "Edge" : "Car") + " " + inspectorTargetId,
            px + 8f, py - 16f);

        if (inspectorIsEdge) {
            EdgeSnap es = findEdgeSnap(snap, inspectorTargetId);
            if (es != null) {
                font.setColor(Color.WHITE);
                font.draw(batch, "State: " + es.state(), px + 8f, py - 34f);
                font.draw(batch, "Flow: " + String.format("%.0f", es.flowVph()) + " veh/h",
                    px + 8f, py - 52f);
                font.draw(batch, "Latency: " + String.format("%.2f", es.latencyMin()) + " min",
                    px + 8f, py - 70f);
                font.draw(batch, "Count: " + es.count(), px + 8f, py - 88f);
            }
        } else {
            var car = findCarSnap(snap, inspectorTargetId);
            if (car != null) {
                font.setColor(Color.WHITE);
                font.draw(batch, "State: " + car.state(), px + 8f, py - 34f);
                font.draw(batch, "Route: " + car.routeIdx(), px + 8f, py - 52f);
                font.draw(batch, "Speed: " + String.format("%.1f", car.speedMps()) + " m/s",
                    px + 8f, py - 70f);
                font.draw(batch, "Hop: " + car.hop(), px + 8f, py - 88f);
            }
        }
        batch.end();

        // Close button
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.8f, 0.2f, 0.2f, 0.9f);
        shapes.rect(sw - 24f, py - h + 8f, 16f, 16f);
        shapes.end();
    }

    private EdgeSnap findEdgeSnap(WorldSnapshot snap, String id) {
        for (var es : snap.edges()) {
            if (es.id().equals(id)) return es;
        }
        return null;
    }

    private com.flowcity.contract.CarSnap findCarSnap(WorldSnapshot snap, String id) {
        for (var c : snap.cars()) {
            if (String.valueOf(c.id()).equals(id)) return c;
        }
        return null;
    }

    private void drawSweepChart(int sw, int sh, WorldSnapshot snap) {
        if (sweepResult == null || sweepResult.points().isEmpty()) return;

        float cx = 100f, cy = sh - 100f;
        float cw = 400f, ch = 250f;

        // Background
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.12f, 0.14f, 0.2f, 0.9f);
        shapes.rect(cx, cy - ch, cw, ch);
        shapes.end();

        // Find min/max demand and cost
        double minD = sweepResult.points().get(0).demand();
        double maxD = sweepResult.points().get(sweepResult.points().size() - 1).demand();
        double maxC = 0;
        for (var p : sweepResult.points()) {
            maxC = Math.max(maxC, Math.max(p.withEdge(), Math.max(p.withoutEdge(), p.optimum())));
        }

        // Shade paradox window
        if (sweepResult.paradoxWindowLow() != null && sweepResult.paradoxWindowHigh() != null) {
            float xl = cx + (float) ((sweepResult.paradoxWindowLow() - minD) / (maxD - minD)) * cw;
            float xr = cx + (float) ((sweepResult.paradoxWindowHigh() - minD) / (maxD - minD)) * cw;
            shapes.begin(ShapeRenderer.ShapeType.Filled);
            shapes.setColor(1f, 0f, 1f, 0.2f); // magenta, semi-transparent
            shapes.rect(xl, cy - ch, xr - xl, ch);
            shapes.end();
        }

        // Draw curves
        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch, "Demand Sweep (candidate: " + sweepCandidateEdge + ")", cx + 8f, cy - 12f);

        // Draw "With Edge" (red dashed)
        batch.setColor(1f, 0.2f, 0.2f, 1f);
        // Draw "Without Edge" (green solid)
        batch.setColor(0.2f, 1f, 0.2f, 1f);
        // Draw "Optimum" (orange dotted)
        batch.setColor(1f, 0.6f, 0f, 1f);
        batch.end();

        // Draw curves with ShapeRenderer lines
        shapes.begin(ShapeRenderer.ShapeType.Line);
        // With Edge - red dashed
        shapes.setColor(1f, 0.2f, 0.2f, 0.8f);
        for (int i = 1; i < sweepResult.points().size(); i++) {
            var p0 = sweepResult.points().get(i - 1);
            var p1 = sweepResult.points().get(i);
            float x0 = cx + (float) ((p0.demand() - minD) / (maxD - minD)) * cw;
            float y0 = cy - ch + (float) (p0.withEdge() / maxC) * ch;
            float x1 = cx + (float) ((p1.demand() - minD) / (maxD - minD)) * cw;
            float y1 = cy - ch + (float) (p1.withEdge() / maxC) * ch;
            shapes.line(x0, y0, x1, y1);
        }
        // Without Edge - green solid
        shapes.setColor(0.2f, 1f, 0.2f, 0.8f);
        for (int i = 1; i < sweepResult.points().size(); i++) {
            var p0 = sweepResult.points().get(i - 1);
            var p1 = sweepResult.points().get(i);
            float x0 = cx + (float) ((p0.demand() - minD) / (maxD - minD)) * cw;
            float y0 = cy - ch + (float) (p0.withoutEdge() / maxC) * ch;
            float x1 = cx + (float) ((p1.demand() - minD) / (maxD - minD)) * cw;
            float y1 = cy - ch + (float) (p1.withoutEdge() / maxC) * ch;
            shapes.line(x0, y0, x1, y1);
        }
        shapes.end();

        // Vertical line at current demand
        double currentDemand = snap.metrics().throughputVph(); // approximate
        float vx = cx + (float) ((currentDemand - minD) / (maxD - minD)) * cw;
        shapes.begin(ShapeRenderer.ShapeType.Line);
        shapes.setColor(0f, 1f, 1f, 1f); // cyan
        shapes.line(vx, cy - ch, vx, cy);
        shapes.end();

        batch.begin();
        font.setColor(Color.CYAN);
        font.draw(batch, "Measured: " + String.format("%.1f", snap.metrics().measuredCommuteMin()) + " min",
            vx + 5f, cy - 12f);
        batch.end();
    }

    private void drawHunterPanel(int sw, int sh) {
        float px = 100f, py = sh - 400f;
        float pw = 350f, ph = 250f;

        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.12f, 0.14f, 0.2f, 0.9f);
        shapes.rect(px, py - ph, pw, ph);
        shapes.setColor(0.4f, 0.45f, 0.55f, 1f);
        shapes.rectLine(px, py, px + pw, py, 1f);
        shapes.end();

        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch, "Paradox Hunter", px + 8f, py - 16f);
        font.setColor(0.8f, 0.8f, 0.8f, 1f);
        font.draw(batch, "Search results (delta min)", px + 8f, py - 34f);

        int row = 0;
        // Panel background (shapes)
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.12f, 0.14f, 0.2f, 0.9f);
        shapes.rect(px, py - ph, pw, ph);
        shapes.setColor(0.4f, 0.45f, 0.55f, 1f);
        shapes.rectLine(px, py, px + pw, py, 1f);
        shapes.end();

        batch.begin();
        if (hunterResults != null && !hunterResults.isEmpty()) {
            for (var r : hunterResults) {
                if (row++ > 8) break;
                float ry = py - 52f - row * PANEL_ROW_H;
                font.setColor(r.deltaMin() > 0 ? Color.RED : Color.GRAY);
                font.draw(batch, String.format("%d. %s  %+.2f min", row, r.edgeName(), r.deltaMin()),
                    px + 8f, ry);
            }
            // Verify button next to the top result
            var top = hunterResults.get(0);
            verifyBtn.set(px + pw - 100f, py - 70f, 95f, 16f);
            font.setColor(Color.WHITE);
            font.draw(batch, "Verify", verifyBtn.x + 6f, verifyBtn.y + 12f);
            // Predicted / measured comparison
            if (verifyDone && verifyEdgeId != null && verifyEdgeId.equals(top.edgeId())) {
                font.setColor(currentPalette.accent);
                font.draw(batch, "Predicted: " + String.format("%.2f", verifyPredicted) + " min  |  "
                    + "Measured: " + String.format("%.2f", verifyMeasured) + " min",
                    px + 8f, py - 90f);
            } else if (verifyRunning) {
                font.setColor(Color.YELLOW);
                font.draw(batch, "Verifying...", px + 8f, py - 90f);
            }
        }
        batch.end();

        // Verify button rect (drawn with shapes)
        if (hunterResults != null && !hunterResults.isEmpty()) {
            var top = hunterResults.get(0);
            verifyBtn.set(px + pw - 100f, py - 70f, 95f, 16f);
            shapes.begin(ShapeRenderer.ShapeType.Filled);
            shapes.setColor(0.2f, 0.22f, 0.28f, 0.9f);
            shapes.rect(verifyBtn.x, verifyBtn.y, verifyBtn.width, verifyBtn.height);
            shapes.setColor(currentPalette.accent.r, currentPalette.accent.g,
                currentPalette.accent.b, 0.5f);
            shapes.rectLine(verifyBtn.x, verifyBtn.y, verifyBtn.x + verifyBtn.width,
                verifyBtn.y, 1f);
            shapes.end();
        }
    }

    private void drawJournalPanel(int sw, int sh, WorldSnapshot snap) {
        float px = sw - PANEL_WIDTH - 20f, py = sh - 320f;
        float pw = PANEL_WIDTH, ph = 220f;

        // Refresh journal events
        List<JournalEvent> events = engine.journalSince(lastJournalTick);
        for (var e : events) {
            journalEvents.add(e);
            lastJournalTick = Math.max(lastJournalTick, e.tick());
        }
        if (journalEvents.size() > 40) {
            journalEvents = journalEvents.subList(journalEvents.size() - 40, journalEvents.size());
        }

        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.12f, 0.14f, 0.2f, 0.9f);
        shapes.rect(px, py - ph, pw, ph);
        shapes.setColor(0.4f, 0.45f, 0.55f, 1f);
        shapes.rectLine(px, py, px + pw, py, 1f);
        shapes.end();

        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch, "Event Journal", px + 8f, py - 16f);

        int row = 0;
        for (int i = journalEvents.size() - 1; i >= 0 && row < 10; i--, row++) {
            var e = journalEvents.get(i);
            float ry = py - 34f - row * PANEL_ROW_H;
            Color c;
            if (e instanceof JournalEvent.TxnAbort) c = Color.MAGENTA;
            else if (e instanceof JournalEvent.Reroute) c = Color.CYAN;
            else if (e instanceof JournalEvent.GraphVersionBump) c = new Color(1f, 0.65f, 0f, 1f);
            else c = Color.WHITE;
            font.setColor(c);
            font.draw(batch, e.getClass().getSimpleName() + " t=" + e.tick(), px + 8f, ry);
        }
        batch.end();
    }

    private void drawScrubberBar(int sw, int sh) {
        float y = 10f;
        float x = 100f;
        float w = sw - 200f;
        float h = SCRUBBER_H;

        // Track
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.2f, 0.22f, 0.28f, 0.9f);
        shapes.rect(x, y, w, h);
        // Handle
        float hx = x + replayScrubber.handlePosition() * w;
        shapes.setColor(replayScrubber.isScrubbing() ? Color.CYAN : Color.WHITE);
        shapes.rect(hx - 4f, y - 4f, 8f, h + 8f);
        shapes.end();

        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch, "Replay Scrubber (" + frameRecorder.size() + " frames)", x - 90f, y + h / 2f + 6f);
        if (replayScrubber.isScrubbing()) {
            font.setColor(Color.CYAN);
            font.draw(batch, "SCRUBBING - Paused", x + w + 10f, y + h / 2f + 6f);
        }
        batch.end();
    }

    /** Draws the OSM attribution in the bottom center when an OSM map is loaded
     *  (SPEC section 8 requirement). */
    private void drawOsmAttribution(int sw, int sh) {
        String attr = "(c) OpenStreetMap contributors";
        GlyphLayout layout = new GlyphLayout();
        layout.setText(font, attr);
        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch, attr, (sw - layout.width) / 2f, 14f);
        batch.end();
    }

    // ===================== Export tools =====================

    private void exportPng() {
        try {
            Path runDir = Paths.get("run");
            Files.createDirectories(runDir);
            String name = "run/flowcity-export-" + Instant.now().toEpochMilli() + ".png";
            Pixmap pixmap = ScreenUtils.getFrameBufferPixmap(
                0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
            // Framebuffer origin is bottom-left; flip vertically for a
            // correctly oriented PNG.
            Pixmap flipped = new Pixmap(pixmap.getWidth(), pixmap.getHeight(),
                pixmap.getFormat());
            int w = pixmap.getWidth(), h = pixmap.getHeight();
            for (int yy = 0; yy < h; yy++) {
                for (int xx = 0; xx < w; xx++) {
                    flipped.drawPixel(xx, h - 1 - yy, pixmap.getPixel(xx, yy));
                }
            }
            PixmapIO.writePNG(Gdx.files.absolute(name), flipped);
            pixmap.dispose();
            flipped.dispose();
            showExportToast("PNG exported to " + name);
        } catch (Exception e) {
            showExportToast("PNG export failed: " + e.getMessage());
        }
    }

    private void exportJson(WorldSnapshot snap) {
        try {
            Path runDir = Paths.get("run");
            Files.createDirectories(runDir);
            String name = "run/flowcity-snapshot-" + Instant.now().toEpochMilli() + ".json";

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("mapId", graph.mapId());
            out.put("mapName", graph.name());
            out.put("exportedAt", Instant.now().toString());
            out.put("demandVph", graph.defaultDemandVph());
            out.put("metrics", snap.metrics());
            out.put("roadGraph", graph);
            List<ParadoxHunter.HunterResult> top5 = (hunterResults == null)
                ? List.of()
                : hunterResults.subList(0, Math.min(5, hunterResults.size()));
            out.put("topHunterResults", top5);

            StringWriter sw = new StringWriter();
            jsonMapper.writeValue(sw, out);
            Files.writeString(Paths.get(name), sw.toString());
            showExportToast("JSON exported to " + name);
        } catch (Exception e) {
            showExportToast("JSON export failed: " + e.getMessage());
        }
    }

    private void showExportToast(String message) {
        exportToastMessage = message;
        exportToastTime = System.currentTimeMillis();
        exportToast = true;
    }

    /** Loads the bundled {@code riverside.json} OSM fixture (offline, no network)
     *  and submits a {@link Command.LoadMap} to the engine.
     *
     *  <p>The fixture is in OSM Overpass format, so it is parsed via {@link
     *  MapLoader}/{@link com.flowcity.osm.OsmParser}, not {@link RoadGraphLoader}
     *  (which expects FlowCity-format preset JSON). The resource lives under
     *  {@code maps/riverside.json} on the classpath, not at the root.
     */
    private void loadBundledMap() {
        try (InputStream is = getClass().getResourceAsStream("/maps/riverside.json")) {
            if (is == null) {
                String msg = "Classpath resource not found: /maps/riverside.json";
                Gdx.app.error("OSM", msg);
                showLoadMapToast("Map load failed: " + msg);
                return;
            }
            // Write the classpath resource to a temp file in run/ so OsmParser
            // (which takes a Path) can read it.
            Path runDir = Paths.get("run");
            Files.createDirectories(runDir);
            Path tmpFile = runDir.resolve("riverside-load.json");
            Files.copy(is, tmpFile, StandardCopyOption.REPLACE_EXISTING);

            Command.LoadMap cmd = mapLoader.load(tmpFile);
            RoadGraph riverside = cmd.graph();
            engine.submit(cmd);
            osmMapLoaded = true;
            staticDirty = true; // reframe camera + rebuild static layer on next render
            showLoadMapToast("Loaded OSM map: riverside");
            Gdx.app.log("OSM", "Loaded riverside.json (" + riverside.nodes().size()
                + " nodes, " + riverside.edges().size() + " edges)");
        } catch (Exception e) {
            Gdx.app.error("OSM", "Failed to load bundled map", e);
            showLoadMapToast("Map load failed: " + e.getMessage());
        }
    }

    private void showLoadMapToast(String message) {
        loadMapToastMessage = message;
        loadMapToastTime = System.currentTimeMillis();
        loadMapToast = true;
    }

    /** Runs a short REFERENCE-mode microsim (5000 ticks) with the given edge
     *  removed, to verify the hunter's predicted impact against a measured
     *  commute time. Runs on a background thread so the UI stays responsive. */
    private void runVerification() {
        new Thread(() -> {
            try {
                RoadGraphLoader loader = new RoadGraphLoader();
                RoadGraph g = loader.load("braess");
                SimulationEngineImpl ve = new SimulationEngineImpl(
                    g, com.flowcity.contract.RunMode.REFERENCE,
                    com.flowcity.contract.SignalMode.FIXED_TIME, 42L);
                ve.start();
                ve.submit(new com.flowcity.contract.Command.RemoveRoad(verifyEdgeId));
                ve.runTicks(5000);
                ve.stop();
                double measured = ve.latest().metrics().measuredCommuteMin();
                verifyMeasured = Double.isNaN(measured) ? Double.NaN : measured;
                verifyDone = true;
            } catch (Exception e) {
                Gdx.app.log("FlowCity", "Verification failed: " + e.getMessage());
                verifyDone = true;
            } finally {
                verifyRunning = false;
            }
        }, "flowcity-verify").start();
    }

    // ===================== Input =====================

    @Override
    public boolean keyDown(int keycode) {
        if (keycode == Input.Keys.ESCAPE) {
            inspectorVisible = false;
            if (replayMode) {
                replayMode = false;
                engine.submit(new com.flowcity.contract.Command.Resume());
            }
            return true;
        }
        switch (keycode) {
            // --- Camera movement (discrete steps) ---
            case Input.Keys.LEFT, Input.Keys.A -> {
                float step = 100f * cameraZoom;
                camera.translate(-step, 0f);
                camera.update();
            }
            case Input.Keys.RIGHT -> {
                float step = 100f * cameraZoom;
                camera.translate(step, 0f);
                camera.update();
            }
            case Input.Keys.UP, Input.Keys.W -> {
                float step = 100f * cameraZoom;
                camera.translate(0f, step);
                camera.update();
            }
            case Input.Keys.DOWN, Input.Keys.S -> {
                float step = 100f * cameraZoom;
                camera.translate(0f, -step);
                camera.update();
            }
            // --- Camera zoom (discrete steps) ---
            case Input.Keys.PLUS, Input.Keys.EQUALS -> {
                cameraZoom = MathUtils.clamp(cameraZoom / 1.2f, MIN_ZOOM, MAX_ZOOM);
                camera.zoom = cameraZoom;
                camera.update();
            }
            case Input.Keys.MINUS -> {
                cameraZoom = MathUtils.clamp(cameraZoom * 1.2f, MIN_ZOOM, MAX_ZOOM);
                camera.zoom = cameraZoom;
                camera.update();
            }
            case Input.Keys.F -> fitView(graph);
            // --- Existing tool / sim controls ---
            case Input.Keys.V -> activeTool = EditorTool.SELECT;
            case Input.Keys.D -> activeTool = EditorTool.DRAW;
            case Input.Keys.B -> activeTool = EditorTool.BULLDOZE;
            case Input.Keys.H -> activeTool = EditorTool.HOTSPOT;
            case Input.Keys.SPACE -> engine.submit(new com.flowcity.contract.Command.Pause());
            case Input.Keys.PERIOD -> engine.submit(new com.flowcity.contract.Command.Resume());
            case Input.Keys.COMMA -> engine.submit(new com.flowcity.contract.Command.Step());
            case Input.Keys.CONTROL_LEFT, Input.Keys.CONTROL_RIGHT -> {
                if (Gdx.input.isKeyPressed(Input.Keys.Z)) {
                    engine.submit(new com.flowcity.contract.Command.Undo());
                }
            }
            case Input.Keys.L -> loadBundledMap();
        }
        return true;
    }

    @Override
    public boolean keyUp(int keycode) { return false; }
    @Override
    public boolean keyTyped(char character) { return false; }

    @Override
    public boolean touchDown(int screenX, int screenY, int pointer, int button) {
        int sh = Gdx.graphics.getHeight();
        Vector2 world = screenToWorld(screenX, screenY);

        // Export buttons (top bar, bottom-up coordinates)
        float buY = sh - screenY;
        if (exportPngBtn.contains(screenX, buY)) {
            exportPng();
            return true;
        }
        if (exportJsonBtn.contains(screenX, buY)) {
            exportJson(engine.latest());
            return true;
        }
        if (loadMapBtn.contains(screenX, buY)) {
            loadBundledMap();
            return true;
        }

        // Palette selector (left rail, bottom-up coordinates)
        if (paletteBtn.contains(screenX, buY)) {
            currentPalette = currentPalette.next();
            return true;
        }

        // Verify button (hunter panel)
        if (hunterVisible && hunterResults != null && !hunterResults.isEmpty()
            && verifyBtn.contains(screenX, buY)) {
            var top = hunterResults.get(0);
            verifyEdgeId = top.edgeId();
            verifyPredicted = top.removedMin();
            verifyDone = false;
            verifyRunning = true;
            runVerification();
            return true;
        }

        // Check scrubber bar
        if (screenY > sh - 40 && screenX > 100 && screenX < Gdx.graphics.getWidth() - 100) {
            float scrubX = screenX - 100f;
            float scrubW = Gdx.graphics.getWidth() - 200f;
            replayScrubber.onDrag(scrubX, scrubW);
            replayMode = true;
            engine.submit(new com.flowcity.contract.Command.Pause());
            return true;
        }

        switch (activeTool) {
            case SELECT -> {
                inspectorVisible = true;
                String edgeId = nearestEdge(world);
                if (edgeId != null) {
                    inspectorTargetId = edgeId;
                    inspectorIsEdge = true;
                } else {
                    String nodeId = nearestNode(world);
                    inspectorTargetId = nodeId != null ? nodeId : "none";
                    inspectorIsEdge = false;
                }
                Gdx.app.log("FlowCity", "SELECT " + inspectorTargetId);
            }
            case DRAW -> {
                if (drawNodeA == null) {
                    drawNodeA = nearestNode(world);
                    Gdx.app.log("FlowCity", "DRAW node A: " + drawNodeA);
                } else {
                    String nodeB = nearestNode(world);
                    if (nodeB != null && !nodeB.equals(drawNodeA)) {
                        engine.submit(new Command.AddRoad(drawNodeA, nodeB, 2, 70.0,
                            new LatencySpec.Linear(380.0)));
                        Gdx.app.log("FlowCity", "AddRoad " + drawNodeA + "->" + nodeB);
                    }
                    drawNodeA = null;
                }
            }
            case BULLDOZE -> {
                String edgeId = nearestEdge(world);
                if (edgeId != null) {
                    Gdx.app.log("FlowCity", "Would remove " + edgeId);
                    engine.submit(new Command.RemoveRoad(edgeId));
                }
            }
            case HOTSPOT -> {
                String nodeId = nearestNode(world);
                if (nodeId != null) {
                    Gdx.app.log("FlowCity", "HOTSPOT toggle " + nodeId);
                }
            }
        }
        return true;
    }

    private Vector2 screenToWorld(int screenX, int screenY) {
        Vector2 v = new Vector2(screenX, screenY);
        viewport.unproject(v);
        return v;
    }

    private String nearestNode(Vector2 world) {
        double bestDist = Double.MAX_VALUE;
        String bestId = null;
        for (Node node : graph.nodes()) {
            double dx = world.x - node.x();
            double dy = world.y - node.y();
            double d = dx * dx + dy * dy;
            if (d < bestDist) {
                bestDist = d;
                bestId = node.id();
            }
        }
        return bestDist < 40000.0 ? bestId : null;
    }

    private String nearestEdge(Vector2 world) {
        double bestDist = Double.MAX_VALUE;
        String bestId = null;
        for (var edge : graph.edges()) {
            var poly = edge.polyline();
            if (poly.size() >= 2) {
                var mid = poly.get(poly.size() / 2);
                double dx = world.x - mid.x();
                double dy = world.y - mid.y();
                double d = dx * dx + dy * dy;
                if (d < bestDist) {
                    bestDist = d;
                    bestId = edge.id();
                }
            }
        }
        return bestDist < 90000.0 ? bestId : null;
    }

    private com.flowcity.contract.Edge findEdge(RoadGraph graph, String id) {
        for (var e : graph.edges()) {
            if (e.id().equals(id)) return e;
        }
        return null;
    }

    /** Build cumulative per-edge polyline lengths for arc-length interpolation. */
    private void buildEdgeCum(RoadGraph g) {
        edgeCum.clear();
        for (var e : g.edges()) {
            var poly = e.polyline();
            float[] cum = new float[poly.size()];
            float running = 0f;
            cum[0] = 0f;
            for (int i = 1; i < poly.size(); i++) {
                var p1 = poly.get(i - 1);
                var p2 = poly.get(i);
                running += (float) Math.hypot(p2.x() - p1.x(), p2.y() - p1.y());
                cum[i] = running;
            }
            edgeCum.put(e.id(), cum);
        }
    }

    // ===================== Lifecycle =====================

    @Override
    public boolean touchCancelled(int screenX, int screenY, int pointer, int button) {
        return false;
    }

    @Override
    public void show() {
        Gdx.input.setInputProcessor(this);
    }

    @Override
    public void hide() {}

    @Override
    public void pause() {}

    @Override
    public void resume() {}

    @Override
    public void resize(int width, int height) {
        viewport.update(width, height, false);
        if (graph != null) fitView(graph);
    }

    /** Frames the camera to show the full graph bounds with a small margin. */
    private void fitView(RoadGraph g) {
        if (g == null) return;
        var b = g.worldBounds();
        float cx = (float) ((b.minX() + b.maxX()) / 2.0);
        float cy = (float) ((b.minY() + b.maxY()) / 2.0);
        float gw = Math.max(1f, (float) (b.maxX() - b.minX()));
        float gh = Math.max(1f, (float) (b.maxY() - b.minY()));
        cameraZoom = MathUtils.clamp(fitZoom(gw, gh, viewport.getWorldWidth(), viewport.getWorldHeight()), MIN_ZOOM, MAX_ZOOM);
        camera.zoom = cameraZoom;
        camera.position.set(cx, cy, 0);
        camera.update();
    }

    static float fitZoom(float gw, float gh, float vw, float vh) {
        return Math.max(gw / vw, gh / vh) * 1.15f;
    }

    @Override
    public void dispose() {
        engine.stop();
        shapes.dispose();
        batch.dispose();
        carTexture.dispose();
        font.dispose();
    }

    // ===================== Inner types =====================

    private enum EditorTool {
        SELECT, DRAW, BULLDOZE, HOTSPOT
    }

    /** Named color palettes (SPEC section 8 Night Aerial plus alternates). */
    private enum Palette {
        NIGHT_AERIAL(
            new Color(0.027f, 0.039f, 0.063f, 1f), // bg #070a10
            new Color(0.129f, 0.169f, 0.216f, 1f), // road #212b37
            new Color(0.200f, 0.251f, 0.310f, 1f), // casing #33404f
            new Color(0.639f, 0.910f, 0.208f, 1f), // free #a3e635
            new Color(0.961f, 0.620f, 0.071f, 1f), // busy #f59e0b
            new Color(1.000f, 0.231f, 0.357f, 1f), // jam #ff3b5c
            new Color(0.133f, 0.910f, 0.941f, 1f), // accent #22d3ee
            new Color(0.871f, 0.275f, 0.941f, 1f), // abort/shock #d946ef
            new Color(0.231f, 0.510f, 0.976f, 1f)  // parked #3b82f6
        ),
        BLUEPRINT_CYAN(
            new Color(0.043f, 0.063f, 0.149f, 1f), // bg #0b1026
            new Color(0.118f, 0.227f, 0.373f, 1f), // road #1e3a5f
            new Color(0.239f, 0.353f, 0.502f, 1f), // casing #3d5a80
            new Color(0.000f, 0.851f, 1.000f, 1f), // free #00d9ff
            new Color(0.298f, 0.788f, 0.941f, 1f), // busy #4cc9f0
            new Color(0.969f, 0.145f, 0.522f, 1f), // jam #f72585
            new Color(0.439f, 0.663f, 1.000f, 1f), // accent #70a9ff
            new Color(0.969f, 0.145f, 0.522f, 1f), // abort/shock #f72585
            new Color(0.298f, 0.788f, 0.941f, 1f)  // parked #4cc9f0
        ),
        THERMAL_JAM(
            new Color(0.039f, 0.039f, 0.039f, 1f), // bg #0a0a0a
            new Color(0.102f, 0.102f, 0.102f, 1f), // road #1a1a1a
            new Color(0.200f, 0.200f, 0.200f, 1f), // casing #333333
            new Color(0.000f, 0.949f, 1.000f, 1f), // free (cold) #00f2ff
            new Color(0.251f, 0.878f, 0.839f, 1f), // busy #40e0d0
            new Color(1.000f, 0.271f, 0.000f, 1f), // jam (hot) #ff4500
            new Color(1.000f, 0.647f, 0.000f, 1f), // accent #ffa500
            new Color(1.000f, 0.000f, 0.000f, 1f), // abort/shock #ff0000
            new Color(0.000f, 1.000f, 1.000f, 1f)  // parked #00ffff
        );

        final Color bg, road, casing, free, busy, jam, accent, abortShock, parked;

        Palette(Color bg, Color road, Color casing, Color free, Color busy,
                Color jam, Color accent, Color abortShock, Color parked) {
            this.bg = bg;
            this.road = road;
            this.casing = casing;
            this.free = free;
            this.busy = busy;
            this.jam = jam;
            this.accent = accent;
            this.abortShock = abortShock;
            this.parked = parked;
        }

        Palette next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }
}
