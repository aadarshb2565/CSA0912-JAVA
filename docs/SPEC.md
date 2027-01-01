# FlowCity — Canonical Design Spec v1.0
Edits to this file require approval from both owners. Agents: this file overrides your instincts.

## 1. Product
Desktop traffic simulator. Draw or import road maps, spawn selfish learning drivers,
add/remove roads WHILE traffic runs. Removing a road can improve everyone's commute
(Braess's paradox) — that is the headline demo.
Level 1: map editor, IDM traffic, STM core, presets.
Level 2 (expands Level 1): live topology edits (drain-then-remove), parking/resume,
congestion-aware route learning, Paradox Lab, demand-sweep chart, Paradox Hunter.

## 2. Modules & ownership
sim-engine : shared immutable contracts. Zero dependencies, zero logic. [joint review]
core-stm   : STM, graph/routing, simulation, analysis, headless CLI.  [Person A]
ui-editor  : LibGDX app, OSM import, renderer, editor, panels.        [Person B]
Hard rule: ui-editor reads only WorldSnapshot + journal; mutates only via Command.
It never touches engine internals. core-stm never imports ui-editor.

## 3. Run modes (ONE engine, three schedulers)
LIVE      parallel phases + STM, sim 30 Hz x timeScale, render 60 fps interpolated
FAST      same, uncapped ticks, rendering optional
REFERENCE single thread, seeded RNG, STM bypassed. Deterministic. Headless-friendly.

## 4. Constants
tick 30 Hz; render 60 fps; IDM a=1.4 b=2.0 s0=2.2 T=1.2 delta=4
laneWidth 3.3 m; carLength 4.6 m; carWidth 2.0 m; jamGap 7.5 m
routes: Yen k<=4 alternatives; cache key (origin, dest, graphVersion, bannedEdge?)
choice: path-size logit P(i) ~ exp(-theta*C_i + ln PS_i); theta default 4, range 0.3-14
  C_i = EMA (alpha 0.3) of that driver-OD's experienced travel times, updated on completion
  PS_i = sum over edges a in route i of (len_a / L_i) * (1 / #routes-using-a)
demand slider 400-8000 veh/h step 100; spawn accumulator += demand/3600 * dt
parking cap 40/node (preset terminals 60); parked cars are off-lane, never block
measurements: completed-trip rolling window 150 s; discard warm-up 600 ticks
equilibrium flag: relative gap < 2% after warm-up
signals FIXED_TIME: cycle 72 s, green split proportional to approach lanes,
  min green 6 s, all-red 2.5 s between phases, seeded per-node offsets
RESERVATION toggle: one STM Ref slot per junction {ownerEdgeId, expiry=now+1.1 s};
  conflict increments abort counter; showcase feature, not default
STM: Ref<T> = AtomicReference of (value, version); txn thread-local read/write sets;
  commit = validate read versions + CAS writes; capped exponential backoff w/ jitter,
  max 8 retries then yield to next tick; global abort/retry counters (LongAdder)
latency (minutes): Constant(t0) | Linear(div): max(flow/div, freeFlow, 0.05)
  | Bpr(t0,cap): t0*(1+0.15*(flow/cap)^4)
flow estimate per edge: (count/(lanes*len)) * meanSpeed * 3600 * lanes  [veh/h]
Linear edges desired speed v0 = vfree*(1-k), k = clamp(count/jam, 0, 0.98);
  jam = floor(lanes*len/7.5). All edges still use IDM car-following.
scale targets: 10k cars LIVE @30 Hz (validate week 2), stretch 25k, 50k headless

## 5. Topology state machine
Edge states OPEN -> CLOSING -> REMOVED.
CLOSING: entry blocked immediately; on-edge cars drive to far node, reroute there.
Commit (when drained): graphVersion++ via STM Ref write -> in-flight routing txns
  that read the old version abort naturally. Emit ShockwaveStarted with BFS hop map
  from both endpoints. Reachability check per active car: destination unreachable
  -> STRANDED -> route to nearest reachable node with free parking -> PARKED.
On EVERY later topology commit: parked cars re-check reachability and auto-resume.
Undo stack: add / remove / reopen. AddRoad defaults 2 lanes 70 kph Linear(380);
  reopens a REMOVED reverse twin if one exists.
Shockwave visual: ring radius = hop * avgEdgeLen metres; front = age/0.3 s per hop;
  node flashes when |hop - front| < 0.55; fade over 6.5 s; invalidated cars flash magenta.

## 6. Braess preset (core-stm resources/braess.json) — the acceptance gate
Nodes: S(0,1820) V(3900,312) W(3900,3328) T(7800,1820) metres.
S,T terminals park 60; V,W signalised park 60.
Edges: SV 2 lanes 70kph Linear(250) | VT 3 lanes 50 Constant(18)
       SW 3 lanes 50 Constant(18)     | WT 2 lanes 70 Linear(250)
       VW "Midspan Connector" 2 lanes 90 Constant(0.5)
OD: S->T share 1.0. Default demand 4000 veh/h, theta 4.
Theory: without VW = 26.0 min; with VW = 32.5 min.
Acceptance: headless REFERENCE runs print measured values for both; measured(with)
must exceed measured(without) by >= 10%. Report measured vs theory honestly.

## 7. Analysis
MSA static assignment: 70 iterations, step 1/k, all-or-nothing per OD against current
  edge flows; returns null if any OD is severed by a banned edge.
Sweep: demand 400..8000 step 316; curves with/without candidate + social optimum (min);
  paradox window = demands where without < with - 0.05.
Hunter: shortlist top 20 OPEN edges by Brandes betweenness * (1 + flow/500);
  MSA-remove each; rank by delta = base - removed; delta > 0.15 min = harmful;
  null result = "severs an OD pair". Optional REFERENCE microsim verify (stretch).
Betweenness recomputed on topology commit.

## 8. Renderer (LibGDX 1.12.1, LWJGL3 backend)
Orthographic camera, world units metres, zoom 0.012-4.2 px/m (log slider),
wheel zoom-at-cursor, drag pan, F = fit. Static layer (roads/blocks/water/nodes/labels)
redrawn only on camera/topology change. Cars: one SpriteBatch, oriented quads,
interpolated prevPos->pos between ticks.
LOD ladder, auto crossfade (smoothstep on log zoom), stops 0.02 / 0.10 / 0.32 / 1.20:
 0 Flow field: edge ribbons width~flow, colour = speed/free-flow ramp; node discs
 1 Density clumps: cars bucketed into ~58 px bins per edge, count-labelled pills
 2 Platoon pips: one oriented dash per 3 cars, lane offsets resolved
 3 Vehicles: individual quads + glass + shadow; z>1.15 headlight cones, brake flare
CLOSING = amber animated dash overlay; REMOVED = faint dashed ghost; PARKED dimmed
with per-node "P n" badge. Route-colour overlay toggle.
Palette (Night Aerial): bg #070a10, road #212b37, casing #33404f, free #a3e635,
 busy #f59e0b, jam #ff3b5c, accent #22d3ee, abort/shock #d946ef, parked #3b82f6.
"© OpenStreetMap contributors" visible whenever an OSM map is loaded.
Panels: HUD metrics; sliders demand/theta/speed/zoom; tools Select/Draw/Bulldoze;
inspector drawer (edge stats, car txn + route probabilities); chart (with/without/
optimum curves, shaded window, measured marker); hunter results; journal; minimap;
replay scrubber (UI records compact x,y,angle,speed frames at 10 Hz x 30 s; scrub
pauses sim; "return to live"). Keys: Space . V D B F 1 2 3 Ctrl+Z Esc +/-.

## 9. OSM import (ui-editor)
Overpass bbox query, drivable-highway filter, cache raw JSON to disk BEFORE parsing
(offline-first; no API keys anywhere). Equirectangular projection:
x=(lon-lon0)*111320*cos(lat0), y=(lat-lat0)*110540. Split ways at shared nodes;
oneway=yes -> 1 directed edge else 2; collapse degree-2 nodes into polylines
(keep geometry for rendering, sum lengths). Defaults: residential 1 lane 30 kph,
tertiary 2/40, primary 2/50; capacity = lanes*1800; Bpr(t0=len/vfree, cap).
Signals from highway=traffic_signals. Bundled offline fixture: riverside-style
OSM-schema JSON (two arterials + midspan bridge, local grid) shipped in resources.

## 10. Threading contract
UI thread -> MPSC command queue -> engine drains at tick boundary -> phases:
commands -> flow update -> spawn -> parallel per-edge IDM (transfers buffered,
edges independent) -> apply transfers/parking serially -> metrics -> immutable
WorldSnapshot published via AtomicReference. UI reads latest() at 60 fps.
Journal: engine-side ring buffer, 4096 events, events carry tick + simTime.
STM refs guard: junction reservations, graphVersion. Private car state = plain
fields owned by the edge-update phase. No synchronized on the hot path.
