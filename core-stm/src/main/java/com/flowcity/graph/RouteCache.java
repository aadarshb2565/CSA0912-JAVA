package com.flowcity.graph;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe cache of k-route pools keyed by (origin, dest, graphVersion,
 * bannedEdgeId).
 *
 * <p>The cache is invalidated when the graph version changes, ensuring that
 * routing results are never stale after a topology commit.
 */
public class RouteCache {

    private static class CacheKey {
        final String origin;
        final String dest;
        final long graphVersion;
        final String bannedEdgeId;

        CacheKey(String origin, String dest, long graphVersion, String bannedEdgeId) {
            this.origin = origin;
            this.dest = dest;
            this.graphVersion = graphVersion;
            this.bannedEdgeId = bannedEdgeId;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof CacheKey k)) {
                return false;
            }
            return graphVersion == k.graphVersion
                && origin.equals(k.origin)
                && dest.equals(k.dest)
                && java.util.Objects.equals(bannedEdgeId, k.bannedEdgeId);
        }

        @Override
        public int hashCode() {
            int h = java.util.Objects.hash(origin, dest, graphVersion);
            h = 31 * h + java.util.Objects.hashCode(bannedEdgeId);
            return h;
        }
    }

    private final Map<CacheKey, List<List<String>>> cache = new ConcurrentHashMap<>();
    private volatile long lastVersion = -1L;

    /**
     * Returns the cached route pool for the given key, or {@code null} if not
     * cached.
     */
    public List<List<String>> get(String origin, String dest, long graphVersion,
                                  String bannedEdgeId) {
        return cache.get(new CacheKey(origin, dest, graphVersion, bannedEdgeId));
    }

    /**
     * Stores a route pool in the cache for the given key.
     */
    public void put(String origin, String dest, long graphVersion, String bannedEdgeId,
                    List<List<String>> routes) {
        cache.put(new CacheKey(origin, dest, graphVersion, bannedEdgeId), List.copyOf(routes));
    }

    /**
     * Clears the entire cache when the graph version changes. Call this after
     * any topology commit.
     */
    public void invalidateOnVersionChange(long newGraphVersion) {
        if (newGraphVersion != lastVersion) {
            cache.clear();
            lastVersion = newGraphVersion;
        }
    }

    /** Returns the number of cached entries. */
    public int size() {
        return cache.size();
    }

    /** Clears all cached entries. */
    public void clear() {
        cache.clear();
    }
}
