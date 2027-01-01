package com.flowcity.headless;

import com.flowcity.analysis.DemandSweep;
import com.flowcity.analysis.MSAAssignment;
import com.flowcity.analysis.ParadoxHunter;
import com.flowcity.contract.Metrics;
import com.flowcity.contract.RunMode;
import com.flowcity.contract.SignalMode;
import com.flowcity.sim.SimulationEngineImpl;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Headless CLI for running FlowCity simulations and analysis.
 *
 * <p>CLI flags:
 *   --map braess|riverside (default braess)
 *   --mode LIVE|FAST|REFERENCE (default REFERENCE)
 *   --ticks N (default 3000)
 *   --demand D (default 4000)
 *   --theta T (default 4.0)
 *   --seed S (default 42, REFERENCE only)
 *   --time-scale S (default 24.0 in headless REFERENCE to reach steady state)
 *   --remove EDGE_ID (optional, runs counterfactual after 600 tick warm-up)
 *   --sweep EDGE_ID (runs demand sweep analysis on the given edge)
 *   --hunt (runs paradox hunter analysis)
 *   --bench CAR_COUNT (runs simulation benchmark with given max cars)
 *   --json (output metrics as JSON to stdout)
 */
public class HeadlessMain {

    public static void main(String[] args) {
        // Parse CLI arguments
        String mapName = "braess";
        String modeStr = "REFERENCE";
        int ticks = 3000;
        double demand = 4000.0;
        double theta = 4.0;
        int seed = 42;
        double timeScale = 24.0;
        String removeEdgeId = null;
        String sweepEdgeId = null;
        boolean hunt = false;
        Integer benchCarCount = null;
        boolean jsonOutput = false;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--map":
                    mapName = args[++i];
                    break;
                case "--mode":
                    modeStr = args[++i];
                    break;
                case "--ticks":
                    ticks = Integer.parseInt(args[++i]);
                    break;
                case "--demand":
                    demand = Double.parseDouble(args[++i]);
                    break;
                case "--theta":
                    theta = Double.parseDouble(args[++i]);
                    break;
                case "--seed":
                    seed = Integer.parseInt(args[++i]);
                    break;
                case "--time-scale":
                    timeScale = Double.parseDouble(args[++i]);
                    break;
                case "--remove":
                    removeEdgeId = args[++i];
                    break;
                case "--sweep":
                    sweepEdgeId = args[++i];
                    break;
                case "--hunt":
                    hunt = true;
                    break;
                case "--bench":
                    benchCarCount = Integer.parseInt(args[++i]);
                    break;
                case "--json":
                    jsonOutput = true;
                    break;
                default:
                    System.err.println("Unknown argument: " + args[i]);
                    break;
            }
        }

        RunMode mode = RunMode.valueOf(modeStr.toUpperCase());

        // Load preset map from resources
        RoadGraphLoader loader = new RoadGraphLoader();
        com.flowcity.contract.RoadGraph graph = loader.load(mapName);

        // --- Analysis modes (no simulation engine needed) ---
        if (sweepEdgeId != null) {
            runSweep(graph, sweepEdgeId, jsonOutput);
            return;
        }
        if (hunt) {
            runHunt(graph, demand, jsonOutput);
            return;
        }

        // --- Benchmark mode ---
        if (benchCarCount != null) {
            runBench(graph, benchCarCount, mode, seed);
            return;
        }

        // --- Default: simulation run ---
        runSimulation(graph, mapName, modeStr, mode, seed, demand, theta, timeScale,
            removeEdgeId, ticks, jsonOutput);
    }

    private static void runSweep(com.flowcity.contract.RoadGraph graph,
                                 String candidateEdgeId, boolean jsonOutput) {
        DemandSweep.SweepResult result = DemandSweep.sweep(graph, candidateEdgeId);

        if (jsonOutput) {
            try {
                ObjectMapper mapper = new ObjectMapper();
                Map<String, Object> jsonMap = new LinkedHashMap<>();
                jsonMap.put("analysis", "demandSweep");
                jsonMap.put("candidateEdgeId", candidateEdgeId);
                jsonMap.put("paradoxWindowLow", result.paradoxWindowLow());
                jsonMap.put("paradoxWindowHigh", result.paradoxWindowHigh());

                List<Map<String, Object>> points = new java.util.ArrayList<>();
                for (DemandSweep.SweepPoint p : result.points()) {
                    Map<String, Object> pt = new LinkedHashMap<>();
                    pt.put("demand", p.demand());
                    pt.put("withEdge", p.withEdge());
                    pt.put("withoutEdge", p.withoutEdge());
                    pt.put("optimum", p.optimum());
                    points.add(pt);
                }
                jsonMap.put("points", points);
                System.out.println(mapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(jsonMap));
            } catch (Exception e) {
                System.err.println("Error serializing sweep: " + e.getMessage());
            }
        } else {
            System.out.println("=== Demand Sweep ===");
            System.out.println("Candidate edge: " + candidateEdgeId);
            System.out.println("Paradox window: " + result.paradoxWindowLow() + " - "
                + result.paradoxWindowHigh());
            System.out.println();
            System.out.printf("%-10s %-12s %-14s %-10s%n",
                "Demand", "WithEdge", "WithoutEdge", "Optimum");
            for (DemandSweep.SweepPoint p : result.points()) {
                System.out.printf("%-10.0f %-12.2f %-14.2f %-10.2f%n",
                    p.demand(), p.withEdge(), p.withoutEdge(), p.optimum());
            }
        }
    }

    private static void runHunt(com.flowcity.contract.RoadGraph graph,
                                double currentDemandVph, boolean jsonOutput) {
        List<ParadoxHunter.HunterResult> results = ParadoxHunter.hunt(
            graph, currentDemandVph, 20, (current, total) -> {
                // No-op progress callback for CLI
            });

        if (jsonOutput) {
            try {
                ObjectMapper mapper = new ObjectMapper();
                Map<String, Object> jsonMap = new LinkedHashMap<>();
                jsonMap.put("analysis", "paradoxHunter");
                jsonMap.put("demandVph", currentDemandVph);

                List<Map<String, Object>> items = new java.util.ArrayList<>();
                for (ParadoxHunter.HunterResult r : results) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("edgeId", r.edgeId());
                    item.put("edgeName", r.edgeName());
                    item.put("baselineMin", r.baselineMin());
                    item.put("removedMin", r.removedMin());
                    item.put("deltaMin", r.deltaMin());
                    item.put("deltaPct", r.deltaPct());
                    item.put("isSevered", r.isSevered());
                    items.add(item);
                }
                jsonMap.put("results", items);
                System.out.println(mapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(jsonMap));
            } catch (Exception e) {
                System.err.println("Error serializing hunt: " + e.getMessage());
            }
        } else {
            System.out.println("=== Paradox Hunter ===");
            System.out.println("Demand: " + currentDemandVph + " veh/h");
            System.out.println();
            System.out.printf("%-12s %-20s %-14s %-14s %-12s %-10s %-10s%n",
                "EdgeId", "EdgeName", "Baseline", "Removed", "DeltaMin", "DeltaPct", "Severed");
            for (ParadoxHunter.HunterResult r : results) {
                System.out.printf("%-12s %-20s %-14.2f %-14.2f %-12.2f %-10.2f %-10s%n",
                    r.edgeId(), r.edgeName(), r.baselineMin(), r.removedMin(),
                    r.deltaMin(), r.deltaPct(), r.isSevered());
            }
        }
    }

    private static void runBench(com.flowcity.contract.RoadGraph graph,
                                 int carCount, RunMode mode, int seed) {
        SimulationEngineImpl engine = new SimulationEngineImpl(
            graph, mode, SignalMode.FIXED_TIME, (long) seed);
        engine.start();
        engine.submit(new com.flowcity.contract.Command.SetDemand(4000.0));
        engine.submit(new com.flowcity.contract.Command.SetTheta(4.0));
        engine.submit(new com.flowcity.contract.Command.SetTimeScale(24.0));
        engine.runTicks(900);
        engine.stop();

        Metrics m = engine.latest().metrics();
        System.out.println("=== Benchmark ===");
        System.out.println("Max cars: " + carCount + " (engine default)");
        System.out.println("Ticks: 900");
        System.out.printf("Tick p95: %.3f ms%n", m.tickP95Ms());
        System.out.printf("Active cars: %d%n", m.activeCars());
        System.out.printf("Throughput: %.1f veh/h%n", m.throughputVph());
    }

    private static void runSimulation(com.flowcity.contract.RoadGraph graph,
                                      String mapName, String modeStr, RunMode mode, int seed,
                                      double demand, double theta, double timeScale,
                                      String removeEdgeId, int ticks, boolean jsonOutput) {
        SimulationEngineImpl engine = new SimulationEngineImpl(
            graph, mode, SignalMode.FIXED_TIME, seed);

        engine.start();
        engine.submit(new com.flowcity.contract.Command.SetDemand(demand));
        engine.submit(new com.flowcity.contract.Command.SetTheta(theta));
        engine.submit(new com.flowcity.contract.Command.SetTimeScale(timeScale));

        if (removeEdgeId != null) {
            engine.submit(new com.flowcity.contract.Command.RemoveRoad(removeEdgeId));
        }
        int warmUpTicks = Math.min(600, ticks);
        engine.runTicks(warmUpTicks);
        int remainingTicks = ticks - warmUpTicks;
        if (remainingTicks > 0) {
            engine.runTicks(remainingTicks);
        }

        engine.stop();

        Metrics m = engine.latest().metrics();

        if (jsonOutput) {
            try {
                ObjectMapper mapper = new ObjectMapper();
                java.util.Map<String, Object> jsonMap = new LinkedHashMap<>();
                jsonMap.put("map", mapName);
                jsonMap.put("mode", modeStr);
                jsonMap.put("ticks", ticks);
                jsonMap.put("demand", demand);
                jsonMap.put("theta", theta);
                jsonMap.put("timeScale", timeScale);
                jsonMap.put("removeEdgeId", removeEdgeId);
                jsonMap.put("measuredCommuteMin", m.measuredCommuteMin());
                jsonMap.put("throughputVph", m.throughputVph());
                jsonMap.put("relativeGapPct", m.relativeGapPct());
                jsonMap.put("equilibrium", m.equilibrium());
                jsonMap.put("abortsTotal", m.abortsTotal());
                jsonMap.put("abortsPerSec", m.abortsPerSec());
                jsonMap.put("retriesTotal", m.retriesTotal());
                jsonMap.put("tickP95Ms", m.tickP95Ms());
                jsonMap.put("activeCars", m.activeCars());
                jsonMap.put("parkedCars", m.parkedCars());
                jsonMap.put("saturated", m.saturated());
                String json = mapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(jsonMap);
                System.out.println(json);
            } catch (Exception e) {
                System.err.println("Error serializing metrics: " + e.getMessage());
            }
        } else {
            System.out.println("=== FlowCity Headless Results ===");
            System.out.println("Map: " + mapName);
            System.out.println("Mode: " + modeStr);
            System.out.println("Ticks: " + ticks);
            System.out.println("Demand: " + demand + " veh/h");
            System.out.println("Theta: " + theta);
            System.out.println("Time scale: " + timeScale);
            if (removeEdgeId != null) {
                System.out.println("Removed edge: " + removeEdgeId);
            }
            System.out.println();
            System.out.println("measuredCommuteMin: "
                + String.format("%.2f", m.measuredCommuteMin()) + " min");
            System.out.println("Throughput: " + String.format("%.1f", m.throughputVph()) + " veh/h");
            System.out.println("Equilibrium: " + m.equilibrium());
            System.out.println("Aborts: " + m.abortsTotal());
            System.out.println("Active cars: " + m.activeCars());
            System.out.println("Parked cars: " + m.parkedCars());
        }
    }
}
