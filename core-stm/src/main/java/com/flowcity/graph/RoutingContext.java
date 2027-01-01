package com.flowcity.graph;

import com.flowcity.contract.Edge;
import com.flowcity.contract.EdgeState;
import com.flowcity.contract.Node;
import com.flowcity.contract.RoadGraph;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable routing context built from a {@link RoadGraph}.
 *
 * <p>Provides adjacency maps (outgoing/incoming edges per node) and edge
 * usability checks. All data is derived from the immutable graph; no mutation
 * occurs after construction.
 *
 * <p>Usable edges are those with {@link EdgeState#OPEN} whose id is not in the
 * banned edge id set (for counterfactual "what-if" analysis in Yen's
 * algorithm).
 */
public final class RoutingContext {

    private final RoadGraph graph;
    private final Set<String> bannedEdgeIds;
    private final Map<String, List<Edge>> outgoing;
    private final Map<String, List<Edge>> incoming;
    private final Map<String, Double> nodeX;
    private final Map<String, Double> nodeY;
    private final Map<String, Edge> edgeById;

    /**
     * Creates a routing context from a graph with no banned edges.
     */
    public RoutingContext(RoadGraph graph) {
        this(graph, Set.of());
    }

    /**
     * Creates a routing context from a graph with a single banned edge id.
     */
    public RoutingContext(RoadGraph graph, String bannedEdgeId) {
        this(graph, bannedEdgeId == null ? Set.of() : Set.of(bannedEdgeId));
    }

    /**
     * Creates a routing context from a graph with a set of banned edge ids.
     */
    public RoutingContext(RoadGraph graph, Set<String> bannedEdgeIds) {
        this.graph = graph;
        this.bannedEdgeIds = bannedEdgeIds;
        this.outgoing = new HashMap<>();
        this.incoming = new HashMap<>();
        this.nodeX = new HashMap<>();
        this.nodeY = new HashMap<>();
        this.edgeById = new HashMap<>();

        for (Node n : graph.nodes()) {
            nodeX.put(n.id(), n.x());
            nodeY.put(n.id(), n.y());
            outgoing.putIfAbsent(n.id(), new ArrayList<>());
            incoming.putIfAbsent(n.id(), new ArrayList<>());
        }

        for (Edge e : graph.edges()) {
            edgeById.put(e.id(), e);
            if (usable(e)) {
                outgoing.computeIfAbsent(e.from(), k -> new ArrayList<>()).add(e);
                incoming.computeIfAbsent(e.to(), k -> new ArrayList<>()).add(e);
            }
        }
    }

    /** Returns the underlying immutable road graph. */
    public RoadGraph graph() {
        return graph;
    }

    /** Returns the set of banned edge ids. */
    public Set<String> bannedEdgeIds() {
        return bannedEdgeIds;
    }

    /**
     * Returns true if the edge is usable: state is OPEN and its id is not
     * banned.
     */
    public boolean usable(Edge e) {
        return e.state() == EdgeState.OPEN && !bannedEdgeIds.contains(e.id());
    }

    /** Returns outgoing usable edges from the given node, or an empty list. */
    public List<Edge> outgoing(String nodeId) {
        return outgoing.getOrDefault(nodeId, List.of());
    }

    /** Returns incoming usable edges to the given node, or an empty list. */
    public List<Edge> incoming(String nodeId) {
        return incoming.getOrDefault(nodeId, List.of());
    }

    /** Returns the x-coordinate of a node, or null if unknown. */
    public Double nodeX(String nodeId) {
        return nodeX.get(nodeId);
    }

    /** Returns the y-coordinate of a node, or null if unknown. */
    public Double nodeY(String nodeId) {
        return nodeY.get(nodeId);
    }

    /** Returns the edge with the given id, or null if not found. */
    public Edge edgeById(String edgeId) {
        return edgeById.get(edgeId);
    }

    /** Returns all node ids in the graph. */
    public Set<String> nodeIds() {
        return nodeX.keySet();
    }

    /** Returns all usable edge ids in the graph. */
    public Set<String> usableEdgeIds() {
        Set<String> result = new HashSet<>();
        for (Edge e : graph.edges()) {
            if (usable(e)) {
                result.add(e.id());
            }
        }
        return result;
    }
}
