package com.flowcity.contract;

import java.util.List;
import java.util.Objects;

/**
 * An immutable road map: nodes, edges, OD pairs, and default simulation settings.
 *
 * <p>Node, edge and OD lists are defensively copied via {@link List#copyOf} so
 * the graph cannot be mutated after construction.
 *
 * <p>Kept invariants: non-null {@code mapId}, {@code name}, {@code attribution},
 * {@code worldBounds}; defensive copies of the node/edge/OD lists. Default
 * demand/theta ranges are UI policy, not DTO invariants, and are not asserted here.
 */
public record RoadGraph(String mapId, String name, String attribution, List<Node> nodes,
                        List<Edge> edges, List<OdPair> odPairs, double defaultDemandVph,
                        double defaultTheta, Bounds worldBounds) {
    public RoadGraph {
        mapId = Objects.requireNonNull(mapId, "mapId");
        name = Objects.requireNonNull(name, "name");
        attribution = Objects.requireNonNull(attribution, "attribution");
        nodes = List.copyOf(nodes);
        edges = List.copyOf(edges);
        odPairs = List.copyOf(odPairs);
        worldBounds = Objects.requireNonNull(worldBounds, "worldBounds");
    }
}
