package com.flowcity.osm;

import com.flowcity.contract.Command;
import com.flowcity.contract.RoadGraph;

import java.nio.file.Path;

/**
 * Orchestrates OSM import: fetch raw JSON from Overpass, cache to disk, parse
 * into an immutable {@link RoadGraph}, and emit a {@link Command.LoadMap}.
 *
 * <p>The cache file is written before parsing (offline-first per SPEC section 9),
 * so subsequent loads can skip the network call entirely.
 */
public class MapLoader {

    private final OverpassClient client = new OverpassClient();
    private final OsmParser parser = new OsmParser();

    /**
     * Parses an already-cached Overpass JSON file and returns a
     * {@link Command.LoadMap}. Fully offline.
     */
    public Command.LoadMap load(Path cacheFile) throws Exception {
        RoadGraph graph = parser.parse(cacheFile);
        return new Command.LoadMap(graph);
    }

    /**
     * Fetches OSM data for {@code bbox} from the Overpass API, caches it to
     * {@code cacheFile}, then parses and returns a {@link Command.LoadMap}.
     */
    public Command.LoadMap fetchAndLoad(String bbox, Path cacheFile) throws Exception {
        client.fetchAndCache(bbox, cacheFile);
        return load(cacheFile);
    }
}
