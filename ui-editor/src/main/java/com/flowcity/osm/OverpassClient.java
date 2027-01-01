package com.flowcity.osm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Queries the Overpass API for drivable-highway ways inside a bounding box and
 * caches the raw JSON to disk before parsing (offline-first; no API keys).
 *
 * <p>The bbox string is expected in the form "south,west,north,east".
 */
public class OverpassClient {

    private static final String OVERPASS_URL = "https://overpass-api.de/api/interpreter";

    /** Overpass QL filter for drivable highways (SPEC section 9). */
    private static final String DRIVABLE_FILTER =
        "motorway|trunk|primary|secondary|tertiary|residential|unclassified|service";

    /**
     * Fetches OSM data for the given bbox from the Overpass API and writes the
     * raw JSON immediately to {@code outputFile}.
     *
     * @param bbox      bounding box as "south,west,north,east"
     * @param outputFile path to write the raw JSON cache file
     * @throws IOException if the network request or file write fails
     */
    public void fetchAndCache(String bbox, Path outputFile) throws IOException {
        String query = "[out:json];"
            + "way[highway~\"^(" + DRIVABLE_FILTER + ")$\"](" + bbox + ");"
            + "out body;"
            + ">"
            + "out skel qt;";

        URL url = new URL(OVERPASS_URL);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(60000);

        try (OutputStream os = conn.getOutputStream()) {
            String body = "data=" + java.net.URLEncoder.encode(query, StandardCharsets.UTF_8);
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }

        int responseCode = conn.getResponseCode();
        if (responseCode != HttpURLConnection.HTTP_OK) {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getErrorStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
                throw new IOException("Overpass API returned HTTP " + responseCode + ": " + sb);
            }
        }

        Files.createDirectories(outputFile.getParent());
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
             var writer = Files.newBufferedWriter(outputFile, StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null) {
                writer.write(line);
                writer.write('\n');
            }
        } finally {
            conn.disconnect();
        }
    }
}
