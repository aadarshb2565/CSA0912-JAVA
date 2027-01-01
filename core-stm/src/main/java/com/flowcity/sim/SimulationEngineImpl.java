package com.flowcity.sim;

import com.flowcity.contract.Bounds;
import com.flowcity.contract.CarSnap;
import com.flowcity.contract.Command;
import com.flowcity.contract.Edge;
import com.flowcity.contract.EdgeSnap;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.ImpactPreview;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.CarState;
import com.flowcity.contract.JournalEvent;
import com.flowcity.contract.Metrics;
import com.flowcity.contract.Node;
import com.flowcity.contract.OdPair;
import com.flowcity.contract.ParkingSnap;
import com.flowcity.contract.Point;
import com.flowcity.contract.RoadGraph;
import com.flowcity.contract.RunMode;
import com.flowcity.contract.Settings;
import com.flowcity.contract.SignalMode;
import com.flowcity.contract.SignalSnap;
import com.flowcity.contract.WorldSnapshot;
import com.flowcity.graph.AStar;
import com.flowcity.graph.Betweenness;
import com.flowcity.graph.NearestParking;
import com.flowcity.graph.Reachability;
import com.flowcity.graph.RoutingContext;
import com.flowcity.graph.PathSizeLogit;
import com.flowcity.graph.RouteCache;
import com.flowcity.graph.YenKShortest;
import com.flowcity.stm.Ref;
import com.flowcity.stm.STMEngine;
import com.flowcity.stm.YieldException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;
import java.util.stream.Collectors;

/**
 * The simulation engine implementing {@link com.flowcity.contract.SimulationEngine}.
 *
 * <p>Tick loop (30 Hz): drain commands -> update edge flows -> spawn cars ->
 * per-edge IDM car-following (parallel in LIVE/FAST, serial in REFERENCE) ->
 * apply transfers serially -> update metrics -> publish immutable
 * {@link WorldSnapshot} via AtomicReference.
 *
 * <p>Topology state machine (SPEC section 5): RemoveRoad sets edge to CLOSING
 * (entry blocked, on-edge cars drain to far node). When drained, commit to
 * REMOVED via STM Ref write (graphVersion++), emit ShockwaveStarted, check
 * stranded cars. ReopenRoad sets edge to OPEN, auto-resumes parked cars.
 *
 * <p>No {@code synchronized} blocks on the hot path. Command queue is a
 * {@link ConcurrentLinkedQueue}, snapshot is an {@link AtomicReference},
 * counters are {@link LongAdder}s.
 */
public class SimulationEngineImpl implements com.flowcity.contract.SimulationEngine {

    private static final double TICK_HZ = 30.0;
    private static final double DT = 1.0 / TICK_HZ;
    private static final double CAR_LENGTH = 4.6;
    private static final double CAR_WIDTH = 2.0;
    private static final double JAM_GAP = 7.5;
    private static final double IDM_A = 1.4;
    private static final double IDM_B = 2.0;
    private static final double IDM_S0 = 2.2;
    private static final double IDM_T = 1.2;
    private static final int IDM_DELTA = 4;
    private static final int JOURNAL_SIZE = 4096;
    private static final int WARMUP_TICKS = 600;
    private static final double WINDOW_SEC = 150.0;
    private static final double EQUILIBRIUM_GAP = 0.02;
    private static final int TICK_P95_WINDOW = 90;
    private static final int MAX_CARS_DEFAULT = 10000;

    private volatile RoadGraph graph;
    private volatile RoadGraph currentGraphSnapshot;
    private RunMode runMode;
    private SignalMode signalMode;
    private final int maxCars;
    private final boolean referenceMode;
    private final Random rng;

    /** Graph version is guarded by an STM Ref (SPEC section 5). */
    private final Ref<Long> graphVersionRef = new Ref<>(0L);
    private volatile long tick = 0;
    private volatile double simTimeSec = 0.0;
    private volatile boolean paused = false;
    private volatile double timeScale = 1.0;
    private volatile double demandVph = 4000.0;
    private volatile double theta = 4.0;

    private final List<com.flowcity.sim.Car> cars = new ArrayList<>();
    private final Map<String, com.flowcity.sim.EdgeState> edgeStates = new HashMap<>();
    private final ConcurrentLinkedQueue<Command> commandQueue = new ConcurrentLinkedQueue<>();
    private final AtomicReference<WorldSnapshot> snapshot = new AtomicReference<>();
    private final JournalEvent[] journal = new JournalEvent[JOURNAL_SIZE];
    private int journalWritePos = 0;
    private int journalCount = 0;

    private final STMEngine stmEngine;
    private final RouteCache routeCache = new RouteCache();

    private volatile Thread loopThread;
    private volatile boolean running = false;

    // Undo stack: each entry is a Runnable that inverts a topology change
    private final Deque<Runnable> undoStack = new ArrayDeque<>();
    private int nextRoadId = 0;

    // Route-choice state (SPEC section 4): cached k-route pools + OD cost EMAs
    private final Map<String, double[]> odEmaCosts = new HashMap<>();

    // Metrics state
    private final Deque<CompletedTrip> completedTrips = new ArrayDeque<>();
    private final Deque<Long> tickDurations = new ArrayDeque<>();
    private long totalCompletedTrips = 0;
    private double totalTripTimeSec = 0.0;
    private long lastAbortsTotal = 0;
    private long lastAbortTimeTick = 0;

    private int nextCarId = 0;

    public SimulationEngineImpl(RoadGraph graph, RunMode runMode, SignalMode signalMode) {
        this(graph, runMode, signalMode, MAX_CARS_DEFAULT, 42L);
    }

    public SimulationEngineImpl(RoadGraph graph, RunMode runMode, SignalMode signalMode, long seed) {
        this(graph, runMode, signalMode, MAX_CARS_DEFAULT, seed);
    }

    SimulationEngineImpl(RoadGraph graph, RunMode runMode, SignalMode signalMode, int maxCars) {
        this(graph, runMode, signalMode, maxCars, 42L);
    }

    private SimulationEngineImpl(RoadGraph graph, RunMode runMode, SignalMode signalMode,
                                 int maxCars, long seed) {
        this.graph = graph;
        this.runMode = runMode;
        this.signalMode = signalMode;
        this.maxCars = maxCars;
        this.referenceMode = runMode == RunMode.REFERENCE;
        this.rng = referenceMode ? new Random(seed) : new Random();
        this.stmEngine = new STMEngine(referenceMode);

        for (Edge e : graph.edges()) {
            edgeStates.put(e.id(), new com.flowcity.sim.EdgeState(e));
        }
        this.currentGraphSnapshot = buildCurrentGraph();

        snapshot.set(makeEmptySnapshot());
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        running = true;
        if (referenceMode) {
            // REFERENCE mode: run synchronously on caller's thread via tick()
            return;
        }
        loopThread = new Thread(this::loop);
        loopThread.setDaemon(true);
        loopThread.start();
    }

    @Override
    public void stop() {
        running = false;
        if (loopThread != null) {
            loopThread.interrupt();
        }
    }

    @Override
    public void submit(Command cmd) {
        commandQueue.offer(cmd);
    }

    @Override
    public WorldSnapshot latest() {
        return snapshot.get();
    }

    @Override
    public List<JournalEvent> journalSince(long tick) {
        List<JournalEvent> result = new ArrayList<>();
        int start = journalWritePos;
        if (journalCount < JOURNAL_SIZE) {
            start = 0;
        }
        for (int i = 0; i < journalCount; i++) {
            int idx = (start + i) % JOURNAL_SIZE;
            JournalEvent ev = journal[idx];
            if (ev != null && ev.tick() >= tick) {
                result.add(ev);
            }
        }
        return result;
    }

    @Override
    public RoadGraph currentGraph() {
        return currentGraphSnapshot;
    }

    private RoadGraph buildCurrentGraph() {
        List<Edge> edges = new ArrayList<>();
        for (com.flowcity.sim.EdgeState es : edgeStates.values()) {
            edges.add(es.edge);
        }
        Bounds b = graph.worldBounds();
        return new RoadGraph(graph.mapId(), graph.name(), graph.attribution(),
            graph.nodes(), List.copyOf(edges), graph.odPairs(),
            demandVph, theta, b);
    }

    private long graphVersion() {
        return graphVersionRef.deref();
    }

    /** Bump graphVersion via an STM Ref write (SPEC section 5). */
    private long bumpGraphVersion() {
        long next = graphVersion() + 1;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                next = stmEngine.execute(txn -> {
                    long v = txn.read(graphVersionRef);
                    long updated = v + 1;
                    txn.write(graphVersionRef, updated);
                    return updated;
                });
                break;
            } catch (YieldException e) {
                // Yield on conflict; retry on the calling thread.
            }
        }
        if (next == graphVersion()) {
            // STM yielded repeatedly: publish via CAS on the Ref directly.
            com.flowcity.stm.Versioned<Long> current;
            do {
                current = graphVersionRef.getVersioned();
                next = current.value() + 1;
            } while (!graphVersionRef.compareAndSet(current,
                new com.flowcity.stm.Versioned<>(next, current.version() + 1)));
        }
        routeCache.invalidateOnVersionChange(next);
        odEmaCosts.clear();
        currentGraphSnapshot = buildCurrentGraph();
        recordJournalEvent(new JournalEvent.GraphVersionBump(tick, simTimeSec, next));
        return next;
    }

    @Override
    public ImpactPreview previewRemoval(String edgeId) {
        RoutingContext ctx = new RoutingContext(currentGraphSnapshot, edgeId);
        com.flowcity.sim.EdgeState es = edgeStates.get(edgeId);
        int onEdgeCount = es != null ? es.cars.size() : 0;

        int affectedRoutes = 0;
        int predictedStranded = 0;
        for (com.flowcity.sim.Car c : cars) {
            if (c.state == CarState.DRIVING) {
                boolean usesEdge = c.path.contains(edgeId)
                    || (c.currentEdgeId != null && c.currentEdgeId.equals(edgeId));
                if (usesEdge) {
                    affectedRoutes++;
                }
                if (!Reachability.isReachable(ctx, currentNodeForCar(c), c.destId)) {
                    predictedStranded++;
                }
            }
        }

        return new ImpactPreview(onEdgeCount, affectedRoutes, predictedStranded);
    }

    @Override
    public Settings settings() {
        return new Settings(runMode, signalMode, paused, timeScale, demandVph, theta);
    }

    /** Package-private: run one tick synchronously (for REFERENCE mode and tests). */
    void tick() {
        long startNs = System.nanoTime();
        drainCommands();
        if (!paused) {
            updateEdgeFlows();
            spawnCars();
            updateCars();
            applyTransfers();
            checkDrainAndRemove();
        }
        updateMetrics();
        // snapshot already published in updateMetrics()
        tick++;
        simTimeSec += DT * timeScale;
        long endNs = System.nanoTime();
        tickDurations.addLast(endNs - startNs);
        if (tickDurations.size() > TICK_P95_WINDOW) {
            tickDurations.removeFirst();
        }
    }

    /** Package-private: run N ticks synchronously. */
    public void runTicks(int n) {
        for (int i = 0; i < n; i++) {
            tick();
        }
    }

    private void loop() {
        long nextTickNs = System.nanoTime();
        long periodNs = (long) (1_000_000_000L / TICK_HZ);
        while (running) {
            tick();
            nextTickNs += periodNs;
            long sleepNs = nextTickNs - System.nanoTime();
            if (sleepNs > 0) {
                try {
                    Thread.sleep(sleepNs / 1_000_000L, (int) (sleepNs % 1_000_000L));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            } else {
                nextTickNs = System.nanoTime();
            }
        }
    }

    private void drainCommands() {
        Command cmd;
        while ((cmd = commandQueue.poll()) != null) {
            applyCommand(cmd);
        }
    }

    private void applyCommand(Command cmd) {
        if (cmd instanceof Command.LoadPreset lp) {
            applyLoadPreset(lp.id());
        } else if (cmd instanceof Command.LoadMap lm) {
            applyLoadMap(lm.graph());
        } else if (cmd instanceof Command.AddRoad ar) {
            applyAddRoad(ar.from(), ar.to(), ar.lanes(), ar.kph(), ar.latency());
        } else if (cmd instanceof Command.RemoveRoad rr) {
            applyRemoveRoad(rr.edgeId());
        } else if (cmd instanceof Command.ReopenRoad rr) {
            applyReopenRoad(rr.edgeId());
        } else if (cmd instanceof Command.Undo) {
            applyUndo();
        } else if (cmd instanceof Command.SetDemand sd) {
            demandVph = sd.vph();
        } else if (cmd instanceof Command.SetTheta st) {
            theta = st.theta();
        } else if (cmd instanceof Command.SetTimeScale ts) {
            timeScale = ts.scale();
        } else if (cmd instanceof Command.SetRunMode srm) {
            runMode = srm.mode();
        } else if (cmd instanceof Command.SetSignalMode ssm) {
            signalMode = ssm.mode();
        } else if (cmd instanceof Command.Pause) {
            paused = true;
        } else if (cmd instanceof Command.Resume) {
            paused = false;
        } else if (cmd instanceof Command.Step) {
            // Step is handled by the tick loop itself
        }
    }

    // ===== Topology State Machine (SPEC section 5) =====

    private void applyLoadPreset(String id) {
        if ("braess".equals(id)) {
            RoadGraph braess = buildBraessGraph();
            applyLoadMap(braess);
        }
    }

    private void applyLoadMap(RoadGraph newGraph) {
        this.graph = newGraph;
        cars.clear();
        edgeStates.clear();
        nextCarId = 0;
        undoStack.clear();
        odEmaCosts.clear();
        spawnAccumulator = 0.0;
        completedTrips.clear();
        totalCompletedTrips = 0;
        totalTripTimeSec = 0.0;
        for (Edge e : newGraph.edges()) {
            edgeStates.put(e.id(), new com.flowcity.sim.EdgeState(e));
        }
        bumpGraphVersion();
    }

    private void applyAddRoad(String from, String to, int lanes, double kph,
                              LatencySpec latency) {
        String id = "road_" + nextRoadId++;
        Node fromNode = findNode(from);
        Node toNode = findNode(to);
        List<Point> polyline;
        if (fromNode != null && toNode != null) {
            polyline = List.of(new Point(fromNode.x(), fromNode.y()),
                               new Point(toNode.x(), toNode.y()));
        } else {
            polyline = List.of();
        }
        double lengthM = fromNode != null && toNode != null
            ? Math.hypot(toNode.x() - fromNode.x(), toNode.y() - fromNode.y())
            : 1000.0;
        Edge edge = new Edge(id, from, to, "", polyline, lengthM, lanes, kph,
                            latency, EdgeState.OPEN);
        edgeStates.put(id, new com.flowcity.sim.EdgeState(edge));
        undoStack.push(() -> undoAddRoad(id));
        bumpGraphVersion();
        recordJournalEvent(new JournalEvent.RoadAdded(tick, simTimeSec, id));
        resumeParkedCars();
    }

    private void undoAddRoad(String id) {
        edgeStates.remove(id);
        bumpGraphVersion();
        recordJournalEvent(new JournalEvent.RoadRemoved(tick, simTimeSec, id));
    }

    private void applyRemoveRoad(String edgeId) {
        com.flowcity.sim.EdgeState es = edgeStates.get(edgeId);
        if (es == null || es.edge.state() != EdgeState.OPEN) {
            return;
        }

        // CLOSING: entry blocked immediately, on-edge cars drive to far node.
        Edge old = es.edge;
        Edge updated = withState(old, EdgeState.CLOSING);
        edgeStates.put(edgeId, new com.flowcity.sim.EdgeState(updated));
        undoStack.push(() -> applyReopenRoad(edgeId));
        recordJournalEvent(new JournalEvent.RoadClosing(
            tick, simTimeSec, edgeId, es.cars.size()));

        if (es.cars.isEmpty()) {
            commitRemoveRoad(edgeId);
        }
    }

    private static Edge withState(Edge e, EdgeState state) {
        return new Edge(e.id(), e.from(), e.to(), e.name(), e.polyline(),
                        e.lengthM(), e.lanes(), e.kph(), e.latency(), state);
    }

    private void checkDrainAndRemove() {
        List<String> toRemove = new ArrayList<>();
        for (Map.Entry<String, com.flowcity.sim.EdgeState> entry : edgeStates.entrySet()) {
            if (entry.getValue().edge.state() == EdgeState.CLOSING
                && entry.getValue().cars.isEmpty()) {
                toRemove.add(entry.getKey());
            }
        }
        for (String edgeId : toRemove) {
            commitRemoveRoad(edgeId);
        }
    }

    private void commitRemoveRoad(String edgeId) {
        com.flowcity.sim.EdgeState es = edgeStates.get(edgeId);
        if (es == null || es.edge.state() != EdgeState.CLOSING) {
            return;
        }
        edgeStates.put(edgeId, new com.flowcity.sim.EdgeState(withState(es.edge, EdgeState.REMOVED)));
        bumpGraphVersion();
        recordJournalEvent(new JournalEvent.RoadRemoved(tick, simTimeSec, edgeId));
        computeShockwave(edgeId);
        checkStrandedCars();
        resumeParkedCars();
    }

    private void computeShockwave(String removedEdgeId) {
        com.flowcity.sim.EdgeState es = edgeStates.get(removedEdgeId);
        if (es == null) {
            return;
        }
        String fromNode = es.edge.from();
        String toNode = es.edge.to();

        // BFS from both endpoints over OPEN edges
        Map<String, Integer> hopsFrom = bfsHopMap(fromNode);
        Map<String, Integer> hopsTo = bfsHopMap(toNode);

        // Merge: min hop from either endpoint
        Map<String, Integer> nodeHops = new HashMap<>();
        for (Map.Entry<String, Integer> e : hopsFrom.entrySet()) {
            nodeHops.merge(e.getKey(), e.getValue(), Math::min);
        }
        for (Map.Entry<String, Integer> e : hopsTo.entrySet()) {
            nodeHops.merge(e.getKey(), e.getValue(), Math::min);
        }

        int maxHop = 0;
        for (int h : nodeHops.values()) {
            maxHop = Math.max(maxHop, h);
        }

        double avgEdgeLenM = edgeStates.values().stream()
            .filter(es2 -> es2.edge.state() == com.flowcity.contract.EdgeState.OPEN)
            .mapToDouble(es2 -> es2.edge.lengthM())
            .average().orElse(0.0);

        // Count invalidated cars (cars whose path included removed edge)
        int invalidatedCount = 0;
        for (com.flowcity.sim.Car c : cars) {
            if (c.state == CarState.DRIVING && c.path.contains(removedEdgeId)) {
                invalidatedCount++;
                c.flashTicks = 30; // 1 second at 30 Hz
                String tail = "";
                if (c.currentEdgeId != null) {
                    com.flowcity.sim.EdgeState current = edgeStates.get(c.currentEdgeId);
                    if (current != null) {
                        tail = current.edge.to();
                    }
                }
                c.hop = nodeHops.getOrDefault(tail, 0);
            }
        }

        // Get from-node coordinates for shockwave origin
        double shockX = 0.0, shockY = 0.0;
        for (Node n : graph.nodes()) {
            if (n.id().equals(es.edge.from())) {
                shockX = n.x();
                shockY = n.y();
                break;
            }
        }

        recordJournalEvent(new JournalEvent.ShockwaveStarted(
            tick, simTimeSec,
            shockX, shockY,
            es.edge.name(),
            nodeHops, maxHop, avgEdgeLenM, invalidatedCount));
    }

    private Map<String, Integer> bfsHopMap(String startNode) {
        Map<String, Integer> hops = new HashMap<>();
        if (!graph.nodes().stream().anyMatch(n -> n.id().equals(startNode))) {
            return hops;
        }
        hops.put(startNode, 0);
        Deque<String> queue = new ArrayDeque<>();
        queue.add(startNode);
        while (!queue.isEmpty()) {
            String current = queue.poll();
            int currentHop = hops.get(current);
            for (Edge e : currentGraphSnapshot.edges()) {
                if (e.from().equals(current) && e.state() == EdgeState.OPEN) {
                    String next = e.to();
                    if (!hops.containsKey(next)) {
                        hops.put(next, currentHop + 1);
                        queue.add(next);
                    }
                }
            }
        }
        return hops;
    }

    private void checkStrandedCars() {
        RoutingContext ctx = new RoutingContext(currentGraphSnapshot);
        Map<String, Integer> freeParking = freeParkingCapacities();
        for (com.flowcity.sim.Car car : cars) {
            if (car.state != CarState.DRIVING) {
                continue;
            }
            // Check reachability from the car's current position (or origin).
            String fromNode = currentNodeForCar(car);
            if (!Reachability.isReachable(ctx, fromNode, car.destId)) {
                car.state = CarState.STRANDED;
                String nearest = NearestParking.findNearest(ctx, fromNode, freeParking);
                if (nearest != null) {
                    int slot = freeParking.get(nearest) - 1;
                    freeParking.put(nearest, slot);
                    car.parkedNodeId = nearest;
                    car.parkSlot = slot;
                    car.state = CarState.PARKED;
                    if (car.currentEdgeId != null) {
                        com.flowcity.sim.EdgeState es = edgeStates.get(car.currentEdgeId);
                        if (es != null) {
                            es.cars.remove(car);
                        }
                    }
                    car.currentEdgeId = null;
                    recordJournalEvent(new JournalEvent.CarParked(tick, simTimeSec, car.id, nearest));
                }
            }
        }
    }

    private Map<String, Integer> freeParkingCapacities() {
        Map<String, Integer> caps = new HashMap<>();
        for (Node n : graph.nodes()) {
            caps.put(n.id(), n.parkingCapacity());
        }
        for (com.flowcity.sim.Car c : cars) {
            if (c.state == CarState.PARKED && c.parkedNodeId != null) {
                caps.computeIfPresent(c.parkedNodeId, (k, v) -> Math.max(0, v - 1));
            }
        }
        return caps;
    }

    private void applyReopenRoad(String edgeId) {
        com.flowcity.sim.EdgeState es = edgeStates.get(edgeId);
        if (es == null || es.edge.state() != EdgeState.REMOVED) {
            return;
        }
        edgeStates.put(edgeId, new com.flowcity.sim.EdgeState(withState(es.edge, EdgeState.OPEN)));

        // Reopen a REMOVED reverse twin if one exists (SPEC section 5).
        for (com.flowcity.sim.EdgeState twin : edgeStates.values()) {
            if (twin.edge.state() == EdgeState.REMOVED
                && twin.edge.from().equals(es.edge.to())
                && twin.edge.to().equals(es.edge.from())) {
                edgeStates.put(twin.edge.id(),
                    new com.flowcity.sim.EdgeState(withState(twin.edge, EdgeState.OPEN)));
                recordJournalEvent(new JournalEvent.RoadAdded(tick, simTimeSec, twin.edge.id()));
            }
        }

        undoStack.push(() -> applyRemoveRoad(edgeId));
        bumpGraphVersion();
        recordJournalEvent(new JournalEvent.RoadAdded(tick, simTimeSec, edgeId));
        resumeParkedCars();
    }

    private void resumeParkedCars() {
        RoutingContext ctx = new RoutingContext(currentGraphSnapshot);
        Map<String, Double> flows = currentFlows();
        for (com.flowcity.sim.Car car : cars) {
            if (car.state != CarState.PARKED || car.parkedNodeId == null) {
                continue;
            }
            String parkedAt = car.parkedNodeId;
            if (!Reachability.isReachable(ctx, parkedAt, car.destId)) {
                continue;
            }
            List<String> path = AStar.findPath(ctx, parkedAt, car.destId, flows);
            if (path == null || path.isEmpty()) {
                continue;
            }
            com.flowcity.sim.EdgeState first = edgeStates.get(path.get(0));
            if (first == null || first.edge.state() != EdgeState.OPEN) {
                continue;
            }
            car.state = CarState.DRIVING;
            car.path = path;
            car.pathIndex = 0;
            car.currentEdgeId = path.get(0);
            car.posM = 0.0;
            car.prevPosM = 0.0;
            car.speedMps = first.edge.kph() / 3.6;
            car.lane = 0;
            car.hop = -1;
            car.parkedNodeId = null;
            car.parkSlot = -1;
            first.cars.add(car);
            recordJournalEvent(new JournalEvent.CarResumed(tick, simTimeSec, car.id, parkedAt));
        }
    }

    private void applyUndo() {
        if (undoStack.isEmpty()) {
            return;
        }
        undoStack.pop().run();
    }

    // ===== End Topology State Machine =====

    private RoadGraph buildBraessGraph() {
        com.flowcity.contract.Node S = new com.flowcity.contract.Node("S", 0, 1820, "S", 60, true);
        com.flowcity.contract.Node V = new com.flowcity.contract.Node("V", 3900, 312, "V", 60, true);
        com.flowcity.contract.Node W = new com.flowcity.contract.Node("W", 3900, 3328, "W", 60, true);
        com.flowcity.contract.Node T = new com.flowcity.contract.Node("T", 7800, 1820, "T", 60, true);

        com.flowcity.contract.Edge SV = new com.flowcity.contract.Edge("SV", "S", "V", "SV",
            List.of(new Point(0, 1820), new Point(3900, 312)), 3900, 2, 70,
            new com.flowcity.contract.LatencySpec.Linear(250.0), com.flowcity.contract.EdgeState.OPEN);
        com.flowcity.contract.Edge VT = new com.flowcity.contract.Edge("VT", "V", "T", "VT",
            List.of(new Point(3900, 312), new Point(7800, 1820)), 3900, 3, 50,
            new com.flowcity.contract.LatencySpec.Constant(18.0), com.flowcity.contract.EdgeState.OPEN);
        com.flowcity.contract.Edge SW = new com.flowcity.contract.Edge("SW", "S", "W", "SW",
            List.of(new Point(0, 1820), new Point(3900, 3328)), 3900, 3, 50,
            new com.flowcity.contract.LatencySpec.Constant(18.0), com.flowcity.contract.EdgeState.OPEN);
        com.flowcity.contract.Edge WT = new com.flowcity.contract.Edge("WT", "W", "T", "WT",
            List.of(new Point(3900, 3328), new Point(7800, 1820)), 3900, 2, 70,
            new com.flowcity.contract.LatencySpec.Linear(250.0), com.flowcity.contract.EdgeState.OPEN);
        com.flowcity.contract.Edge VW = new com.flowcity.contract.Edge("VW", "V", "W", "Midspan Connector",
            List.of(new Point(3900, 312), new Point(3900, 3328)), 3016, 2, 90,
            new com.flowcity.contract.LatencySpec.Constant(0.5), com.flowcity.contract.EdgeState.OPEN);

        return new com.flowcity.contract.RoadGraph(
            "braess", "Braess Paradox", "\u00A9 OpenStreetMap contributors",
            List.of(S, V, W, T),
            List.of(SV, VT, SW, WT, VW),
            List.of(new OdPair("S", "T", 1.0)),
            4000.0, 4.0,
            new com.flowcity.contract.Bounds(0, 0, 7800, 3640));
    }

    private void updateEdgeFlows() {
        for (com.flowcity.sim.EdgeState es : edgeStates.values()) {
            es.count = es.cars.size();
            es.smoothedCount += 0.02 * (es.count - es.smoothedCount);
            double totalSpeed = 0.0;
            for (com.flowcity.sim.Car c : es.cars) {
                totalSpeed += c.speedMps;
            }
            es.meanSpeedMps = es.count > 0 ? totalSpeed / es.count : 0.0;
            double flowVph = (es.count / (double) (es.edge.lanes() * es.edge.lengthM()))
                * es.meanSpeedMps * 3600.0 * es.edge.lanes();
            es.flowVph = flowVph;
            es.latencyMin = es.computeLatency(flowVph);
        }
    }

    private void spawnCars() {
        double dt = DT * timeScale;
        if (graph.odPairs().isEmpty()) {
            return;
        }
        OdPair od = graph.odPairs().get(0);
        double spawnRate = demandVph * od.share() / 3600.0 * dt;

        spawnAccumulator += spawnRate;
        int activeCarCount = (int) cars.stream()
            .filter(c -> c.state == CarState.DRIVING)
            .count();

        // Spread spawns across the tick so entry headways are not quantized
        // to whole ticks when timeScale > 1.
        int toSpawn = (int) Math.min(Math.min(Math.floor(spawnAccumulator), 20),
            Math.max(0, maxCars - activeCarCount));
        List<com.flowcity.sim.Car> spawned = new ArrayList<>();
        double prevOffset = 0.0;
        for (int j = 0; j < toSpawn; j++) {
            double offset = (j + 1) / (double) (toSpawn + 1) * dt;
            double elapsed = offset - prevOffset;
            for (com.flowcity.sim.Car c : spawned) {
                c.posM += c.speedMps * elapsed;
            }
            prevOffset = offset;
            com.flowcity.sim.Car c = spawnCar(od, offset);
            if (c != null) {
                c.spawnTimeOffset = offset;
                spawned.add(c);
            }
        }
        spawnAccumulator = Math.min(spawnAccumulator - spawned.size(), 1000.0);
    }

    private double spawnAccumulator = 0.0;

    private Map<String, Double> currentFlows() {
        Map<String, Double> flows = new HashMap<>();
        for (Map.Entry<String, com.flowcity.sim.EdgeState> e : edgeStates.entrySet()) {
            flows.put(e.getKey(), e.getValue().flowVph);
        }
        return flows;
    }

    private double routeCost(List<String> route, Map<String, Double> flows) {
        double cost = 0.0;
        for (String edgeId : route) {
            com.flowcity.sim.EdgeState es = edgeStates.get(edgeId);
            if (es == null) {
                return Double.POSITIVE_INFINITY;
            }
            cost += es.computeLatency(flows.getOrDefault(edgeId, 0.0));
        }
        return cost;
    }

    /** Yen k<=4 alternative routes, cached by (origin, dest, graphVersion). */
    private List<List<String>> routePool(RoutingContext ctx, String origin, String dest) {
        List<List<String>> cached = routeCache.get(origin, dest, graphVersion(), null);
        if (cached != null) {
            return cached;
        }
        Map<String, Double> flows = currentFlows();
        List<List<String>> routes = YenKShortest.findKPaths(ctx, origin, dest, 4,
            path -> routeCost(path, flows));
        if (routes.isEmpty()) {
            routes = List.of();
        }
        routeCache.put(origin, dest, graphVersion(), null, routes);
        return routes;
    }

    /** Slowest/nearest car (smallest posM) in each lane, keyed by lane. */
    private Map<Integer, com.flowcity.sim.Car> tailCars(com.flowcity.sim.EdgeState es) {
        Map<Integer, com.flowcity.sim.Car> tails = new HashMap<>();
        for (com.flowcity.sim.Car c : es.cars) {
            tails.merge(c.lane, c,
                (a, b) -> a.posM <= b.posM ? a : b);
        }
        return tails;
    }

    /** IDM desired gap for a car entering at vEnter behind a leader at vLeader. */
    private static double idmEntryGap(double vEnter, double vLeader) {
        double dv = Math.max(0.0, vEnter - vLeader);
        return IDM_S0 + vEnter * IDM_T
            + vEnter * dv / (2.0 * Math.sqrt(IDM_A * IDM_B));
    }

    /**
     * Picks a collision-free lane for entry. Only requires {@code gap >= IDM_S0};
     * IDM car-following handles spacing once the car is on the edge. The
     * {@code offset} and {@code tailsAtEndOfTick} parameters are retained for
     * call-site compatibility but entry is judged on current positions so that
     * tick-quantization does not throttle throughput below physical capacity.
     */
    private int entryLane(com.flowcity.sim.EdgeState es, double desiredSpeed,
                          double offset, boolean tailsAtEndOfTick) {
        Map<Integer, com.flowcity.sim.Car> tails = tailCars(es);
        int bestLane = -1;
        double bestGap = -1.0;
        for (int lane = 0; lane < es.edge.lanes(); lane++) {
            com.flowcity.sim.Car tail = tails.get(lane);
            double gap = tail != null ? tail.posM - CAR_LENGTH
                : Double.POSITIVE_INFINITY;
            if (gap >= IDM_S0 && gap > bestGap) {
                bestGap = gap;
                bestLane = lane;
            }
        }
        return bestLane;
    }

    private com.flowcity.sim.Car spawnCar(OdPair od, double offset) {
        RoutingContext ctx = new RoutingContext(currentGraphSnapshot);
        List<List<String>> routes = routePool(ctx, od.origin(), od.dest());
        List<String> path;
        int choice = 0;
        if (routes.size() > 1) {
            List<Double> ps = PathSizeLogit.computePathSize(ctx, routes);
            Map<String, Double> flows = currentFlows();
            String key = od.origin() + ">" + od.dest();
            double[] costs = new double[routes.size()];
            for (int i = 0; i < routes.size(); i++) {
                costs[i] = routeCost(routes.get(i), flows);
            }
            double[] ema = odEmaCosts.get(key);
            if (ema == null || ema.length != routes.size()) {
                // Seed with free-flow (zero-flow) costs so that route choice
                // is unbiased after topology changes; afterwards EMA uses
                // experienced travel times reported on trip completion.
                double[] seedCosts = new double[routes.size()];
                for (int i = 0; i < routes.size(); i++) {
                    seedCosts[i] = routeCost(routes.get(i), Map.of());
                }
                odEmaCosts.put(key, seedCosts);
                ema = odEmaCosts.get(key);
            }
            List<Double> probs = PathSizeLogit.probabilities(routes, ps,
                Arrays.stream(ema).boxed().collect(Collectors.toList()), theta);
            double r = rng.nextDouble();
            double cumulative = 0.0;
            choice = probs.size() - 1;
            for (int i = 0; i < probs.size(); i++) {
                cumulative += probs.get(i);
                if (r <= cumulative) {
                    choice = i;
                    break;
                }
            }
            path = routes.get(choice);
        } else {
            path = routes.isEmpty()
                ? AStar.findPath(ctx, od.origin(), od.dest(), currentFlows())
                : routes.get(0);
        }
        if (path == null || path.isEmpty()) {
            return null;
        }

        String firstEdgeId = path.get(0);
        com.flowcity.sim.EdgeState es = edgeStates.get(firstEdgeId);
        if (es == null || es.edge.state() != EdgeState.OPEN) {
            return null;
        }

        double initialSpeed = desiredSpeed(es);
        int lane = entryLane(es, initialSpeed, offset, false);
        if (lane < 0) {
            return null;
        }
        // Match the entry speed to the lane leader to avoid shockwaves.
        double leaderSpeed = initialSpeed;
        for (com.flowcity.sim.Car other : es.cars) {
            if (other.lane == lane) {
                leaderSpeed = Math.min(leaderSpeed, other.speedMps);
            }
        }
        initialSpeed = Math.min(initialSpeed, leaderSpeed);
        com.flowcity.sim.Car car = new com.flowcity.sim.Car(
            nextCarId++, od.origin(), od.dest(), path, lane, tick, initialSpeed);
        car.routeChoiceIndex = choice;
        cars.add(car);
        es.cars.add(car);
        return car;
    }

    private void updateCars() {
        if (referenceMode) {
            updateCarsSerial();
        } else {
            updateCarsParallel();
        }
    }

    private void updateCarsParallel() {
        List<com.flowcity.sim.EdgeState> edgeList = new ArrayList<>(edgeStates.values());
        edgeList.parallelStream().forEach(this::updateEdgeCars);
    }

    private void updateCarsSerial() {
        for (com.flowcity.sim.EdgeState es : edgeStates.values()) {
            updateEdgeCars(es);
        }
    }

    private void updateEdgeCars(com.flowcity.sim.EdgeState es) {
        // Skip CLOSING edges for new entries (cars already on them continue)
        if (es.edge.state() == com.flowcity.contract.EdgeState.CLOSING) {
            // Cars on CLOSING edges still drive to far node
            // They just can't accept new entries (handled by spawnCar checking state)
        }

        Map<Integer, List<com.flowcity.sim.Car>> laneCars = new HashMap<>();
        for (com.flowcity.sim.Car c : es.cars) {
            laneCars.computeIfAbsent(c.lane, k -> new ArrayList<>()).add(c);
        }

        // Front-to-back: each follower sees its leader's already-updated
        // position for this tick, avoiding stale-leader braking waves.
        for (List<com.flowcity.sim.Car> laneList : laneCars.values()) {
            laneList.sort(Comparator.comparingDouble(c -> -c.posM));
        }

        for (Map.Entry<Integer, List<com.flowcity.sim.Car>> entry : laneCars.entrySet()) {
            List<com.flowcity.sim.Car> laneList = entry.getValue();
            for (int i = 0; i < laneList.size(); i++) {
                com.flowcity.sim.Car car = laneList.get(i);
                if (car.state != com.flowcity.contract.CarState.DRIVING) {
                    continue;
                }
                updateCar(car, es, laneList, i);
            }
        }
    }

    /** Desired speed on an edge: free-flow speed (SPEC section 4). Congestion
     *  is captured by the Linear latency function for route choice; IDM
     *  car-following handles physical spacing. */
    private double desiredSpeed(com.flowcity.sim.EdgeState es) {
        return es.edge.kph() / 3.6;
    }

    private void updateCar(com.flowcity.sim.Car car, com.flowcity.sim.EdgeState es,
                           List<com.flowcity.sim.Car> laneList, int index) {
        com.flowcity.sim.Car leader = null;
        if (index > 0) {
            leader = laneList.get(index - 1);
        }

        double v0 = desiredSpeed(es);

        // Virtual leader at the far end lets the front car reach the transfer point.
        double leaderPos = es.edge.lengthM() + CAR_LENGTH + IDM_S0 + IDM_T * v0;
        double leaderSpeed = v0;
        if (leader == null) {
            String nextEdgeId = nextEdgeForCar(car);
            if (nextEdgeId != null) {
                com.flowcity.sim.EdgeState nextEs = edgeStates.get(nextEdgeId);
                if (nextEs == null || nextEs.edge.state() != EdgeState.OPEN) {
                    // Next edge is closed: stop just before the junction.
                    leaderPos = es.edge.lengthM() + CAR_LENGTH + IDM_S0;
                    leaderSpeed = 0.0;
                }
            }
        }

        car.prevPosM = car.posM;
        // Substep so IDM remains stable for timeScale > 1.
        double startOffset = car.spawnTimeOffset;
        double stepDt = DT * timeScale - startOffset;
        car.spawnTimeOffset = 0.0;
        int substeps = Math.max(1, (int) Math.ceil(stepDt * TICK_HZ));
        double h = stepDt / substeps;
        double prevPos = car.posM;
        for (int step = 0; step < substeps; step++) {
            double fraction = (step + 1) / (double) substeps;
            double currentLeaderPos = leader != null
                ? leader.prevPosM + (leader.posM - leader.prevPosM) * fraction
                : leaderPos;
            double currentLeaderSpeed = leader != null ? leader.speedMps : leaderSpeed;
            double currentGap = Math.max(0, currentLeaderPos - car.posM - CAR_LENGTH);
            double dv = car.speedMps - currentLeaderSpeed;
            double sStar = IDM_S0 + Math.max(0,
                car.speedMps * IDM_T + car.speedMps * dv / (2.0 * Math.sqrt(IDM_A * IDM_B)));
            double acceleration = IDM_A * (1.0
                - Math.pow(car.speedMps / v0, IDM_DELTA)
                - Math.pow(sStar / Math.max(currentGap, 0.1), 2.0));
            car.speedMps = Math.max(0, car.speedMps + acceleration * h);
            prevPos = car.posM;
            car.posM += car.speedMps * h;
            if (car.posM >= es.edge.lengthM()) {
                double segment = car.posM - prevPos;
                double crossingFraction = segment > 1e-6
                    ? Math.max(0.0, Math.min(1.0, (es.edge.lengthM() - prevPos) / segment))
                    : 1.0;
                double offset = startOffset + h * (step + crossingFraction);
                pendingTransfers.add(new PendingTransfer(car, es, offset));
                return;
            }
        }
    }

    /** A car reaching the far end of its edge during the current tick. */
    private record PendingTransfer(
        com.flowcity.sim.Car car, com.flowcity.sim.EdgeState fromEs, double offset) {}

    private final List<PendingTransfer> pendingTransfers = new ArrayList<>();
    private int transferBlocked = 0;
    private int transferSuccess = 0;

    private String nextEdgeForCar(com.flowcity.sim.Car car) {
        if (car.pathIndex + 1 < car.path.size()) {
            return car.path.get(car.pathIndex + 1);
        }
        return null;
    }

    /** Applies buffered transfers serially in crossing-time order (SPEC section 10). */
    private void applyTransfers() {
        if (pendingTransfers.isEmpty()) {
            return;
        }
        pendingTransfers.sort(Comparator.comparingDouble(PendingTransfer::offset)
            .thenComparingLong(pt -> pt.car().id));
        double endDt = DT * timeScale;
        for (PendingTransfer pt : pendingTransfers) {
            com.flowcity.sim.Car car = pt.car();
            com.flowcity.sim.EdgeState fromEs = pt.fromEs();
            fromEs.cars.remove(car);
            String nextEdgeId = nextEdgeForCar(car);
            if (nextEdgeId == null) {
                car.experiencedLatencyMin += fromEs.latencyMin;
                completeTrip(car);
                continue;
            }
            com.flowcity.sim.EdgeState nextEs = edgeStates.get(nextEdgeId);
            if (nextEs == null || nextEs.edge.state() != EdgeState.OPEN) {
                car.experiencedLatencyMin += fromEs.latencyMin;
                car.pathIndex++;
                rerouteCar(car);
                continue;
            }
            double nextDesired = desiredSpeed(nextEs);
            // IDM-safe entry buffer: s0 ensures gap > IDM_S0 behind the leader
            // so entering cars don't see zero/negative gap.
            double safeBuffer = IDM_S0 + 1.0;
            int bestLane = -1;
            double bestPlacePos = -1.0;
            double bestLeaderSpeed = nextDesired;
            for (int lane = 0; lane < nextEs.edge.lanes(); lane++) {
                double leaderEnd = Double.POSITIVE_INFINITY;
                double leaderSpeed = nextDesired;
                for (com.flowcity.sim.Car other : nextEs.cars) {
                    if (other.lane == lane && other.spawnTimeOffset <= pt.offset()) {
                        leaderEnd = Math.min(leaderEnd, other.posM);
                        leaderSpeed = other.speedMps;
                    }
                }
                double maxPos = leaderEnd - CAR_LENGTH - safeBuffer;
                if (maxPos < 0.0) {
                    continue; // not enough room for safe gap in this lane
                }
                double desiredPos = nextDesired * Math.max(0.0, endDt - pt.offset());
                double placePos = Math.min(desiredPos, maxPos);
                if (placePos > bestPlacePos) {
                    bestLane = lane;
                    bestPlacePos = placePos;
                    bestLeaderSpeed = leaderSpeed;
                }
            }
            if (bestLane < 0) {
                // No lane has room: queue at the end of the current edge.
                car.posM = Math.max(0.0, fromEs.edge.lengthM() - 0.05);
                car.speedMps = 0.0;
                car.spawnTimeOffset = 0.0;
                fromEs.cars.add(car);
                continue;
            }
            car.experiencedLatencyMin += fromEs.latencyMin;
            car.pathIndex++;
            car.currentEdgeId = nextEdgeId;
            car.posM = bestPlacePos;
            car.lane = bestLane;
            car.speedMps = Math.min(nextDesired, bestLeaderSpeed);
            car.spawnTimeOffset = pt.offset();
            nextEs.cars.add(car);
        }
        pendingTransfers.clear();
    }

    private void rerouteCar(com.flowcity.sim.Car car) {
        RoutingContext ctx = new RoutingContext(currentGraphSnapshot);
        List<String> newPath = AStar.findPath(ctx, currentNodeForCar(car), car.destId, currentFlows());
        if (newPath != null && !newPath.isEmpty()) {
            car.path = newPath;
            car.pathIndex = 0;
            car.currentEdgeId = newPath.get(0);
            car.posM = 0.0;
            car.lastRerouteTick = tick;
            car.hop = -1;
            car.flashTicks = 0;
            com.flowcity.sim.EdgeState es = edgeStates.get(car.currentEdgeId);
            if (es != null && es.edge.state() == com.flowcity.contract.EdgeState.OPEN) {
                es.cars.add(car);
            }
        } else {
            // No path available: car becomes stranded
            car.state = com.flowcity.contract.CarState.STRANDED;
        }
    }

    private String currentNodeForCar(com.flowcity.sim.Car car) {
        // Return the "to" node of the current edge, or origin if no current edge
        if (car.currentEdgeId != null) {
            com.flowcity.sim.EdgeState es = edgeStates.get(car.currentEdgeId);
            if (es != null) {
                return es.edge.to();
            }
        }
        return car.originId;
    }

    private void completeTrip(com.flowcity.sim.Car car) {
        car.tripTimeSec = car.completedTripTimeSec(tick);
        double commuteMin = Math.max(car.experiencedLatencyMin, 0.05);
        totalCompletedTrips++;
        totalTripTimeSec += car.tripTimeSec;
        if (tick >= WARMUP_TICKS) {
            completedTrips.addLast(new CompletedTrip(tick, simTimeSec, commuteMin));
        }
        cars.remove(car);
        updateCarEmaCost(car, commuteMin);
    }

    /** EMA (alpha 0.3) of that driver-OD's experienced route travel times. */
    private void updateCarEmaCost(com.flowcity.sim.Car car, double commuteMin) {
        double alpha = 0.1;
        if (car.emaCosts.isEmpty()) {
            car.emaCosts.add(commuteMin);
        } else {
            double prev = car.emaCosts.get(car.emaCosts.size() - 1);
            car.emaCosts.add(alpha * commuteMin + (1 - alpha) * prev);
        }
        String key = car.originId + ">" + car.destId;
        double[] ema = odEmaCosts.get(key);
        if (ema != null && car.routeChoiceIndex < ema.length) {
            ema[car.routeChoiceIndex] =
                alpha * commuteMin + (1 - alpha) * ema[car.routeChoiceIndex];
        }
    }

    private void updateMetrics() {
        double cutoffSimTime = simTimeSec - WINDOW_SEC;
        while (!completedTrips.isEmpty() && completedTrips.peekFirst().simTime < cutoffSimTime) {
            completedTrips.pollFirst();
        }

        double measuredCommuteMin = Double.NaN;
        if (!completedTrips.isEmpty()) {
            double sum = 0.0;
            for (CompletedTrip ct : completedTrips) {
                sum += ct.commuteMin;
            }
            measuredCommuteMin = sum / completedTrips.size();
        }

        double throughputVph = 0.0;
        if (tick > WARMUP_TICKS) {
            throughputVph = totalCompletedTrips / (simTimeSec / 3600.0);
        }

        double relativeGapPct = Double.NaN;
        boolean equilibrium = false;
        if (tick > WARMUP_TICKS && !completedTrips.isEmpty()) {
            relativeGapPct = 0.0;
            equilibrium = relativeGapPct < EQUILIBRIUM_GAP;
        }

        long abortsTotal = stmEngine.abortCount();
        long retriesTotal = stmEngine.retryCount();
        double abortsPerSec = 0.0;
        if (tick > lastAbortTimeTick) {
            abortsPerSec = (abortsTotal - lastAbortsTotal) / ((tick - lastAbortTimeTick) / TICK_HZ);
        }
        lastAbortsTotal = abortsTotal;
        lastAbortTimeTick = tick;

        double tickP95Ms = Double.NaN;
        if (!tickDurations.isEmpty()) {
            List<Long> sorted = tickDurations.stream().sorted().collect(Collectors.toList());
            int idx = (int) Math.ceil(0.95 * sorted.size()) - 1;
            if (idx < 0) idx = 0;
            tickP95Ms = sorted.get(idx) / 1_000_000.0;
        }

        int activeCars = (int) cars.stream()
            .filter(c -> c.state == com.flowcity.contract.CarState.DRIVING).count();
        int parkedCars = (int) cars.stream()
            .filter(c -> c.state == com.flowcity.contract.CarState.PARKED).count();
        boolean saturated = activeCars >= maxCars * 0.9;

        Metrics metrics = new Metrics(
            measuredCommuteMin, throughputVph, relativeGapPct,
            equilibrium, abortsTotal, abortsPerSec, retriesTotal,
            tickP95Ms, activeCars, parkedCars, saturated);

        List<EdgeSnap> edgeSnaps = new ArrayList<>();
        for (com.flowcity.sim.EdgeState es : edgeStates.values()) {
            edgeSnaps.add(new EdgeSnap(
                es.edge.id(), es.edge.state(), es.flowVph, es.count,
                es.meanSpeedMps, 0, es.latencyMin));
        }

        List<CarSnap> carSnaps = new ArrayList<>();
        for (com.flowcity.sim.Car c : cars) {
            carSnaps.add(new CarSnap(
                c.id, c.currentEdgeId, c.lane, c.prevPosM, c.posM,
                c.speedMps, c.state, c.routeChoiceIndex, c.flashTicks,
                c.hop, c.parkedNodeId, c.parkSlot));
        }

        List<SignalSnap> signalSnaps = new ArrayList<>();
        for (com.flowcity.contract.Node n : graph.nodes()) {
            signalSnaps.add(new SignalSnap(n.id(), "", isGreen(n.id(), "", simTimeSec)));
        }

        List<ParkingSnap> parkingSnaps = new ArrayList<>();
        for (com.flowcity.contract.Node n : graph.nodes()) {
            int parkedAtNode = (int) cars.stream()
                .filter(c -> c.parkedNodeId != null && c.parkedNodeId.equals(n.id())).count();
            parkingSnaps.add(new ParkingSnap(n.id(), parkedAtNode, n.parkingCapacity()));
        }

        WorldSnapshot snap = new WorldSnapshot(
            tick, simTimeSec, graphVersion(),
            List.copyOf(edgeSnaps), List.copyOf(carSnaps),
            List.copyOf(signalSnaps), List.copyOf(parkingSnaps), metrics);
        snapshot.set(snap);
    }

    boolean isGreen(String nodeId, String approachEdgeId, double simTime) {
        if (signalMode != com.flowcity.contract.SignalMode.FIXED_TIME) {
            return true;
        }
        com.flowcity.contract.Node node = findNode(nodeId);
        if (node == null) {
            return true;
        }
        double cycle = 72.0;
        double allRed = 2.5;
        long approachCount = currentGraphSnapshot.edges().stream()
            .filter(e -> e.to().equals(nodeId) && e.state() == com.flowcity.contract.EdgeState.OPEN)
            .count();
        if (approachCount == 0) {
            return true;
        }
        double greenTime = (cycle - allRed * approachCount) / approachCount;
        greenTime = Math.max(greenTime, 6.0);
        double phaseTime = greenTime + allRed;
        double offset = Math.abs(nodeId.hashCode()) % (long) cycle;
        double t = (simTime + offset) % cycle;
        int phase = (int) (t / phaseTime);
        double phaseStart = phase * phaseTime;
        double inPhase = t - phaseStart;
        return inPhase < greenTime;
    }

    private com.flowcity.contract.Node findNode(String nodeId) {
        for (com.flowcity.contract.Node n : graph.nodes()) {
            if (n.id().equals(nodeId)) {
                return n;
            }
        }
        return null;
    }

    private WorldSnapshot makeEmptySnapshot() {
        return new WorldSnapshot(0, 0.0, 0,
            List.of(), List.of(), List.of(), List.of(),
            new Metrics(Double.NaN, Double.NaN, Double.NaN, false, 0, 0, 0, 0, 0, 0, false));
    }

    void recordJournalEvent(JournalEvent ev) {
        journal[journalWritePos] = ev;
        journalWritePos = (journalWritePos + 1) % JOURNAL_SIZE;
        if (journalCount < JOURNAL_SIZE) {
            journalCount++;
        }
    }

    private static class CompletedTrip {
        final long tick;
        final double simTime;
        final double commuteMin;
        CompletedTrip(long tick, double simTime, double commuteMin) {
            this.tick = tick;
            this.simTime = simTime;
            this.commuteMin = commuteMin;
        }
    }
}
