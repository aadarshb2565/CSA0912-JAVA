package com.flowcity.osm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flowcity.contract.CarState;
import com.flowcity.contract.Edge;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.Node;
import com.flowcity.contract.OdPair;
import com.flowcity.contract.Point;
import com.flowcity.contract.RoadGraph;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Parses a cached Overpass JSON file into an immutable {@link RoadGraph}.
 *
 * <p>Works fully offline if the cache file exists. Uses only Jackson for JSON
 * parsing -- no external OSM libraries. All graph structures use defensive
 * copies ({@link List#copyOf}) so the returned {@link RoadGraph} is genuinely
 * immutable and safe for concurrent reads.
 *
 * <p>Projection: equirectangular, {@code x = (lon - lon0) * 111320 * cos(lat0)},
 * {@code y = (lat - lat0) * 110540}, using the first OSM node as the reference
 * origin ({@code lon0}, {@code lat0}).
 */
public class OsmParser {

    private static final double LAT_TO_M = 110540.0;
    private static final double LON_TO_M = 111320.0;

    private static final int DEFAULT_PARKING_CAPACITY = 40;

    private static final Map<String, HighwayDefaults> HIGHWAY_DEFAULTS = Map.of(
        "residential", new HighwayDefaults(1, 30.0, 1800.0),
        "tertiary", new HighwayDefaults(2, 40.0, 3600.0),
        "primary", new HighwayDefaults(2, 50.0, 3600.0)
    );

    private static class HighwayDefaults {
        final int lanes;
        final double kph;
        final double capacityVph;

        HighwayDefaults(int lanes, double kph, double capacityVph) {
            this.lanes = lanes;
            this.kph = kph;
            this.capacityVph = capacityVph;
        }
    }

    private static class NodeInfo {
        final long id;
        final double lat;
        final double lon;
        final double x;
        final double y;
        final Map<String, String> tags;

        NodeInfo(long id, double lat, double lon, double x, double y,
                 Map<String, String> tags) {
            this.id = id;
            this.lat = lat;
            this.lon = lon;
            this.x = x;
            this.y = y;
            this.tags = tags;
        }
    }

    private static class WayInfo {
        final long id;
        final List<Long> nodeIds;
        final Map<String, String> tags;

        WayInfo(long id, List<Long> nodeIds, Map<String, String> tags) {
            this.id = id;
            this.nodeIds = nodeIds;
            this.tags = tags;
        }
    }

    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * Parses the cached Overpass JSON file into a {@link RoadGraph}.
     *
     * @param jsonFile path to the pre-cached Overpass JSON file
     * @return immutable road graph
     * @throws IOException if the file cannot be read or parsed
     */
    public RoadGraph parse(Path jsonFile) throws IOException {
        byte[] json = Files.readAllBytes(jsonFile);
        JsonNode root = mapper.readTree(json);
        JsonNode elements = root.get("elements");

        // --- First pass: collect OSM nodes and determine reference origin ---
        Map<Long, NodeInfo> osmNodes = new HashMap<>();
        double lon0 = 0.0;
        double lat0 = 0.0;
        boolean originSet = false;

        for (JsonNode el : elements) {
            if (!"node".equals(el.get("type").asText())) {
                continue;
            }
            long id = el.get("id").asLong();
            double lat = el.get("lat").asDouble();
            double lon = el.get("lon").asDouble();
            if (!originSet) {
                lon0 = lon;
                lat0 = lat;
                originSet = true;
            }
            double cosLat0 = Math.cos(Math.toRadians(lat0));
            double x = (lon - lon0) * LON_TO_M * cosLat0;
            double y = (lat - lat0) * LAT_TO_M;
            Map<String, String> tags = readTags(el.get("tags"));
            osmNodes.put(id, new NodeInfo(id, lat, lon, x, y, tags));
        }

        // --- Second pass: collect OSM ways ---
        List<WayInfo> ways = new ArrayList<>();
        for (JsonNode el : elements) {
            if (!"way".equals(el.get("type").asText())) {
                continue;
            }
            long id = el.get("id").asLong();
            List<Long> nodeIds = new ArrayList<>();
            for (JsonNode nid : el.get("nodes")) {
                nodeIds.add(nid.asLong());
            }
            Map<String, String> tags = readTags(el.get("tags"));
            ways.add(new WayInfo(id, nodeIds, tags));
        }

        // --- Detect signalised nodes (node or way has highway=traffic_signals) ---
        Set<Long> signalisedNodeIds = new HashSet<>();
        for (NodeInfo ni : osmNodes.values()) {
            if ("traffic_signals".equals(ni.tags.get("highway"))) {
                signalisedNodeIds.add(ni.id);
            }
        }
        for (WayInfo w : ways) {
            if ("traffic_signals".equals(w.tags.get("highway"))) {
                for (long nid : w.nodeIds) {
                    signalisedNodeIds.add(nid);
                }
            }
        }

        // --- Find shared nodes (appear in more than one way) -> intersections ---
        Map<Long, Integer> nodeWayCount = new HashMap<>();
        for (WayInfo w : ways) {
            Set<Long> unique = new HashSet<>(w.nodeIds);
            for (long nid : unique) {
                nodeWayCount.merge(nid, 1, Integer::sum);
            }
        }
        Set<Long> sharedNodes = new HashSet<>();
        for (Map.Entry<Long, Integer> entry : nodeWayCount.entrySet()) {
            if (entry.getValue() > 1) {
                sharedNodes.add(entry.getKey());
            }
        }

        // --- Split ways at shared nodes, build edges with degree-2 collapse ---
        List<Edge> edges = new ArrayList<>();
        Set<Long> graphNodeIds = new HashSet<>();
        int edgeCounter = 0;

        for (WayInfo w : ways) {
            List<List<Long>> segments = splitAtShared(w.nodeIds, sharedNodes);
            HighwayDefaults def = HIGHWAY_DEFAULTS.getOrDefault(
                w.tags.get("highway"), new HighwayDefaults(1, 30.0, 1800.0));
            boolean oneway = "yes".equals(w.tags.get("oneway"));

            for (List<Long> segment : segments) {
                if (segment.size() < 2) {
                    continue;
                }

                // Build polyline and sum lengths; intermediate nodes are degree-2
                // and are collapsed into this single edge's polyline.
                List<Point> polyline = new ArrayList<>();
                double totalLengthM = 0.0;
                for (int i = 0; i < segment.size(); i++) {
                    NodeInfo ni = osmNodes.get(segment.get(i));
                    if (ni == null) {
                        continue;
                    }
                    polyline.add(new Point(ni.x, ni.y));
                    if (i > 0) {
                        NodeInfo prev = osmNodes.get(segment.get(i - 1));
                        totalLengthM += dist(ni.x, ni.y, prev.x, prev.y);
                    }
                }

                if (polyline.size() < 2 || totalLengthM <= 0.0) {
                    continue;
                }

                String from = String.valueOf(segment.get(0));
                String to = String.valueOf(segment.get(segment.size() - 1));
                graphNodeIds.add(Long.parseLong(from));
                graphNodeIds.add(Long.parseLong(to));

                double t0Min = totalLengthM / 1000.0 / def.kph * 60.0;
                List<Point> forwardPoly = List.copyOf(polyline);
                Edge forward = new Edge(
                    "e" + edgeCounter++, from, to, w.tags.getOrDefault("highway", ""),
                    forwardPoly, totalLengthM, def.lanes, def.kph,
                    new LatencySpec.Bpr(t0Min, def.capacityVph), EdgeState.OPEN);
                edges.add(forward);

                if (!oneway) {
                    List<Point> reversePoly = new ArrayList<>();
                    for (int i = polyline.size() - 1; i >= 0; i--) {
                        reversePoly.add(polyline.get(i));
                    }
                    Edge reverse = new Edge(
                        "e" + edgeCounter++, to, from,
                        w.tags.getOrDefault("highway", ""),
                        List.copyOf(reversePoly), totalLengthM, def.lanes, def.kph,
                        new LatencySpec.Bpr(t0Min, def.capacityVph), EdgeState.OPEN);
                    edges.add(reverse);
                }
            }
        }

        // --- Build Node list for graph nodes only (endpoints of collapsed edges) ---
        List<Node> nodes = new ArrayList<>();
        for (long nid : graphNodeIds) {
            NodeInfo ni = osmNodes.get(nid);
            if (ni == null) {
                continue;
            }
            nodes.add(new Node(String.valueOf(nid), ni.x, ni.y, "",
                DEFAULT_PARKING_CAPACITY, signalisedNodeIds.contains(nid)));
        }

        // --- Build OD pairs ---
        List<OdPair> odPairs = new ArrayList<>();
        boolean needDefault = true;
        
        if (!odPairs.isEmpty()) {
            Set<String> nodeIds = new HashSet<>();
            for (Node n : nodes) nodeIds.add(n.id());
            needDefault = false;
            for (OdPair od : odPairs) {
                if (!nodeIds.contains(od.origin()) || !nodeIds.contains(od.dest()) || od.origin().equals(od.dest())) {
                    needDefault = true;
                    break;
                }
            }
        }
        
        if (needDefault) {
            // Pick a = node with min x, b = node with max x (tie-break by id)
            Node a = null, b = null;
            for (Node n : nodes) {
                if (a == null || n.x() < a.x() - 1e-9 || (Math.abs(n.x() - a.x()) < 1e-9 && n.id().compareTo(a.id()) < 0)) a = n;
                if (b == null || n.x() > b.x() + 1e-9 || (Math.abs(n.x() - b.x()) < 1e-9 && n.id().compareTo(b.id()) < 0)) b = n;
            }
            odPairs = List.of(new OdPair(a.id(), b.id(), 0.6), new OdPair(b.id(), a.id(), 0.4));
            
            // Assert reachability using BFS over usable edges
            Map<String, List<String>> adj = new HashMap<>();
            for (Edge e : edges) adj.computeIfAbsent(e.from(), k -> new ArrayList<>()).add(e.to());
            Set<String> visited = new HashSet<>();
            Deque<String> queue = new ArrayDeque<>();
            queue.add(a.id());
            visited.add(a.id());
            while (!queue.isEmpty()) {
                String cur = queue.poll();
                for (String nb : adj.getOrDefault(cur, List.of())) {
                    if (!visited.contains(nb)) {
                        visited.add(nb);
                        queue.add(nb);
                    }
                }
            }
            if (!visited.contains(b.id())) {
                throw new IllegalStateException("OD pair " + a.id() + " -> " + b.id() + " is not reachable over usable edges");
            }
        }
        
        double defaultDemandVph = 3400.0;
        double defaultTheta = 4.0;
        
        // --- Bounds over graph nodes ---
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (Node n : nodes) {
            minX = Math.min(minX, n.x());
            minY = Math.min(minY, n.y());
            maxX = Math.max(maxX, n.x());
            maxY = Math.max(maxY, n.y());
        }
        com.flowcity.contract.Bounds bounds = new com.flowcity.contract.Bounds(
            minX == Double.MAX_VALUE ? 0 : minX,
            minY == Double.MAX_VALUE ? 0 : minY,
            maxX == -Double.MAX_VALUE ? 0 : maxX,
            maxY == -Double.MAX_VALUE ? 0 : maxY);

        return new RoadGraph(
            "riverside", "Riverside", "© OpenStreetMap contributors",
            List.copyOf(nodes), List.copyOf(edges), List.copyOf(odPairs),
            defaultDemandVph, defaultTheta, bounds);
    }

    /** Splits a way's node list at shared (intersection) nodes. */
    private static List<List<Long>> splitAtShared(List<Long> nodeIds, Set<Long> sharedNodes) {
        List<List<Long>> segments = new ArrayList<>();
        if (nodeIds.size() < 2) {
            return segments;
        }
        List<Long> current = new ArrayList<>();
        current.add(nodeIds.get(0));
        for (int i = 1; i < nodeIds.size(); i++) {
            long nid = nodeIds.get(i);
            current.add(nid);
            if (sharedNodes.contains(nid) && i < nodeIds.size() - 1) {
                segments.add(new ArrayList<>(current));
                current = new ArrayList<>();
                current.add(nid);
            }
        }
        if (current.size() > 1) {
            segments.add(current);
        }
        return segments;
    }

    private static double dist(double x1, double y1, double x2, double y2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        return Math.sqrt(dx * dx + dy * dy);
    }

    private static Map<String, String> readTags(JsonNode tagsNode) {
        if (tagsNode == null || !tagsNode.isObject()) {
            return Map.of();
        }
        Map<String, String> tags = new HashMap<>();
        tagsNode.fields().forEachRemaining(entry ->
            tags.put(entry.getKey(), entry.getValue().asText()));
        return Map.copyOf(tags);
    }
}
