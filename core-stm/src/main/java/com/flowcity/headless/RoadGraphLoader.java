package com.flowcity.headless;

import com.flowcity.contract.Edge;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.LatencySpec;
import com.flowcity.contract.Node;
import com.flowcity.contract.OdPair;
import com.flowcity.contract.Point;
import com.flowcity.contract.RoadGraph;
import com.flowcity.contract.Bounds;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads RoadGraph from JSON resources (braess.json, riverside.json) using Jackson.
 */
public class RoadGraphLoader {

    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * Loads a named preset map from the classpath resources.
     *
     * @param mapName "braess" or "riverside"
     * @return RoadGraph
     */
    public RoadGraph load(String mapName) {
        String resourceName = "/" + mapName + ".json";
        try (InputStream is = getClass().getResourceAsStream(resourceName)) {
            if (is == null) {
                throw new IllegalArgumentException("Map resource not found: " + resourceName);
            }
            JsonNode root = mapper.readTree(is);
            return parseRoadGraph(root);
        } catch (Exception e) {
            throw new RuntimeException("Failed to load map: " + mapName, e);
        }
    }

    private RoadGraph parseRoadGraph(JsonNode root) {
        String mapId = root.has("mapId") ? root.get("mapId").asText() : "unknown";
        String name = root.has("name") ? root.get("name").asText() : "Unknown";
        String attribution = root.has("attribution") ? root.get("attribution").asText()
            : "\u00A9 OpenStreetMap contributors";
        double defaultDemandVph = root.has("defaultDemandVph")
            ? root.get("defaultDemandVph").asDouble() : 4000.0;
        double defaultTheta = root.has("defaultTheta")
            ? root.get("defaultTheta").asDouble() : 4.0;

        // Parse bounds
        Bounds bounds = parseBounds(root.get("worldBounds"));

        // Parse nodes
        Map<String, Node> nodeMap = new HashMap<>();
        List<Node> nodes = new ArrayList<>();
        for (JsonNode n : root.get("nodes")) {
            String id = n.get("id").asText();
            double x = n.get("x").asDouble();
            double y = n.get("y").asDouble();
            String nameStr = n.has("name") ? n.get("name").asText() : id;
            int parkingCapacity = n.has("parkingCapacity")
                ? n.get("parkingCapacity").asInt() : 40;
            boolean signalised = n.has("signalised") && n.get("signalised").asBoolean();
            Node node = new Node(id, x, y, nameStr, parkingCapacity, signalised);
            nodeMap.put(id, node);
            nodes.add(node);
        }

        // Parse edges
        List<Edge> edges = new ArrayList<>();
        for (JsonNode e : root.get("edges")) {
            String id = e.get("id").asText();
            String from = e.get("from").asText();
            String to = e.get("to").asText();
            String nameStr = e.has("name") ? e.get("name").asText() : id;
            List<Point> polyline = parsePolyline(e.get("polyline"));
            double lengthM = e.get("lengthM").asDouble();
            int lanes = e.get("lanes").asInt();
            double kph = e.get("kph").asDouble();
            LatencySpec latency = parseLatencySpec(e.get("latency"));
            EdgeState state = EdgeState.valueOf(
                e.has("state") ? e.get("state").asText() : "OPEN");
            Edge edge = new Edge(id, from, to, nameStr, polyline,
                lengthM, lanes, kph, latency, state);
            edges.add(edge);
        }

        // Parse OD pairs
        List<OdPair> odPairs = new ArrayList<>();
        for (JsonNode od : root.get("odPairs")) {
            String origin = od.get("origin").asText();
            String dest = od.get("dest").asText();
            double share = od.has("share") ? od.get("share").asDouble() : 1.0;
            odPairs.add(new OdPair(origin, dest, share));
        }

        return new RoadGraph(mapId, name, attribution,
            List.copyOf(nodes), List.copyOf(edges), List.copyOf(odPairs),
            defaultDemandVph, defaultTheta, bounds);
    }

    private Bounds parseBounds(JsonNode boundsNode) {
        if (boundsNode == null) {
            return new Bounds(0, 0, 1000, 1000);
        }
        return new Bounds(
            boundsNode.get("minX").asDouble(),
            boundsNode.get("minY").asDouble(),
            boundsNode.get("maxX").asDouble(),
            boundsNode.get("maxY").asDouble());
    }

    private List<Point> parsePolyline(JsonNode polyNode) {
        List<Point> points = new ArrayList<>();
        for (JsonNode p : polyNode) {
            points.add(new Point(p.get(0).asDouble(), p.get(1).asDouble()));
        }
        return List.copyOf(points);
    }

    private LatencySpec parseLatencySpec(JsonNode latNode) {
        String type = latNode.get("type").asText();
        if ("Constant".equals(type)) {
            return new LatencySpec.Constant(latNode.get("t0Min").asDouble());
        } else if ("Linear".equals(type)) {
            return new LatencySpec.Linear(latNode.get("divisor").asDouble());
        } else if ("Bpr".equals(type)) {
            return new LatencySpec.Bpr(
                latNode.get("t0Min").asDouble(),
                latNode.get("capacityVph").asDouble());
        }
        throw new IllegalArgumentException("Unknown latency type: " + type);
    }
}
