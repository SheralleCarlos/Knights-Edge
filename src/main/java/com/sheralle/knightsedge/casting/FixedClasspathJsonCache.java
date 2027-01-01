package com.sheralle.knightsedge.casting;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.security.DigestInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Process-wide cache for immutable, hash-pinned classpath JSON assets. */
final class FixedClasspathJsonCache {
    private record Key(Class<?> anchor, String resource) {}
    private record Asset(JsonObject root, String sha256, long bytes) {}

    private static final ConcurrentMap<Key, Asset> ASSETS = new ConcurrentHashMap<>();
    private static final ConcurrentMap<Key, AtomicInteger> FULL_READS = new ConcurrentHashMap<>();

    /**
     * Returns a fresh top-level read-only view backed by the one validated parsed tree.
     * Callers may replace/remove top-level members on the returned object, but must deep-copy
     * a nested value before modifying it. Fixed asset consumers only read nested values.
     */
    static JsonObject read(Class<?> anchor, String resource, String expectedSha256, long maximumBytes,
                           Set<String> selected) {
        if (anchor == null || resource == null || !resource.startsWith("/") || resource.indexOf('\\') >= 0)
            throw new IllegalArgumentException("Fixed JSON resource path");
        if (expectedSha256 == null || !expectedSha256.matches("(?i)[0-9a-f]{64}"))
            throw new IllegalArgumentException("Fixed JSON SHA-256");
        if (maximumBytes <= 0)throw new IllegalArgumentException("Fixed JSON byte budget");
        Set<String> selection = selected == null ? null : Set.copyOf(selected);
        String expected = expectedSha256.toUpperCase(java.util.Locale.ROOT);
        Key key = new Key(anchor, resource);
        Asset asset = ASSETS.computeIfAbsent(key, ignored -> load(key, expected, maximumBytes));
        if (!asset.sha256().equals(expected))throw new IllegalStateException("Fixed JSON identity changed for " + resource);
        if (asset.bytes() > maximumBytes)throw new IllegalStateException("Fixed JSON byte budget changed for " + resource);
        return view(asset.root(), selection);
    }

    static int physicalFullReads(Class<?> anchor, String resource) {
        AtomicInteger count = FULL_READS.get(new Key(anchor, resource));
        return count == null ? 0 : count.get();
    }

    private static Asset load(Key key, String expected, long maximumBytes) {
        try (InputStream raw = key.anchor().getResourceAsStream(key.resource())) {
            if (raw == null)throw new IOException("Missing fixed JSON " + key.resource());
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            BoundedInputStream bounded = new BoundedInputStream(raw, maximumBytes);
            JsonObject root;
            try (DigestInputStream bytes = new DigestInputStream(bounded, digest);
                 JsonReader reader = new JsonReader(new InputStreamReader(bytes, StandardCharsets.UTF_8))) {
                root = JsonParser.parseReader(reader).getAsJsonObject();
                if (reader.peek() != JsonToken.END_DOCUMENT)throw new IOException("Trailing fixed JSON data");
            }
            String actual = HexFormat.of().withUpperCase().formatHex(digest.digest());
            FULL_READS.computeIfAbsent(key, ignored -> new AtomicInteger()).incrementAndGet();
            if (!actual.equals(expected))throw new IOException("Fixed JSON hash " + key.resource());
            return new Asset(root, actual, bounded.consumed());
        } catch (IOException | NoSuchAlgorithmException | RuntimeException failure) {
            throw new IllegalStateException("Fixed JSON asset rejected: " + key.resource(), failure);
        }
    }

    private static JsonObject view(JsonObject root, Set<String> selected) {
        JsonObject result = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : root.entrySet())
            if (selected == null || selected.contains(entry.getKey()))result.add(entry.getKey(), entry.getValue());
        return result;
    }

    private static final class BoundedInputStream extends FilterInputStream {
        private final long maximum;
        private long consumed;

        BoundedInputStream(InputStream raw, long maximum) {
            super(raw);
            this.maximum = maximum;
        }

        long consumed() { return consumed; }

        @Override public int read() throws IOException {
            int value = in.read();
            if (value >= 0)record(1);
            return value;
        }

        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
            if (length == 0)return 0;
            long allowance = maximum - consumed;
            int boundedLength = (int)Math.min(length, Math.max(1L, allowance + 1L));
            int count = in.read(bytes, offset, boundedLength);
            if (count > 0)record(count);
            return count;
        }

        private void record(long count) throws IOException {
            consumed += count;
            if (consumed > maximum)throw new IOException("Fixed JSON byte budget");
        }
    }

    private FixedClasspathJsonCache() {}
}
