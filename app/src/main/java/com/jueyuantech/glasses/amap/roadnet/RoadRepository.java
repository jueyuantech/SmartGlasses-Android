package com.jueyuantech.glasses.amap.roadnet;

import android.content.Context;
import android.util.Log;

import com.amap.api.navi.model.NaviLatLng;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Reads nearby road geometry from the prepared local road package without blocking callbacks. */
public final class RoadRepository {
    private static final String TAG = "RoadRepository";
    private static final byte[] ROAD_MAGIC = "DPROADS1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] DIRECTORY_MAGIC = "DPTILES1".getBytes(StandardCharsets.US_ASCII);
    private static final int FORMAT_VERSION = 1;
    private static final int ROAD_HEADER_BYTES = 32;
    private static final int ROAD_INDEX_ENTRY_BYTES = 20;
    private static final int COORDINATE_SCALE = 1_000_000;
    private static final int QUERY_RADIUS_METERS = 700;
    private static final int REFRESH_DISTANCE_METERS = 300;
    private static final int MAX_WAYS = 512;
    private static final int MAX_POINTS = 12_000;
    private static final long REFRESH_INTERVAL_MS = 120_000L;
    private static final long MIN_REFRESH_INTERVAL_MS = 20_000L;
    private static final long FAILURE_RETRY_DELAY_MS = 10_000L;
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    /** One road polyline converted into the same GCJ-02 coordinates as AMap. */
    public static final class Road {
        public final List<NaviLatLng> points;

        public Road(List<NaviLatLng> points) {
            this.points = Collections.unmodifiableList(points);
        }
    }

    private final Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Object lock = new Object();
    private final Object assetLock = new Object();
    private final Map<Integer, ProvinceAsset> openAssets = new HashMap<>();
    private final RoadDataPackageManager packageManager;
    private RoadManifest manifest;
    private File packageDirectory;
    private Snapshot latest;
    private long nextRequestAllowedAtMs;
    private boolean requestRunning;
    private boolean closed;

    public RoadRepository(Context context) {
        this.context = context.getApplicationContext();
        packageManager = new RoadDataPackageManager(this.context);
    }

    public void requestAround(NaviLatLng amapLocation) {
        if (amapLocation == null) {
            return;
        }
        NaviLatLng requestCenter = new NaviLatLng(
                amapLocation.getLatitude(),
                amapLocation.getLongitude());
        long now = System.currentTimeMillis();
        synchronized (lock) {
            if (closed || requestRunning || now < nextRequestAllowedAtMs
                    || isFresh(latest, requestCenter, now)) {
                return;
            }
            requestRunning = true;
            try {
                executor.execute(() -> load(requestCenter));
            } catch (RejectedExecutionException error) {
                requestRunning = false;
                Log.d(TAG, "Road request skipped after shutdown");
            }
        }
    }

    public List<Road> roadsNear(NaviLatLng amapLocation) {
        if (amapLocation == null) {
            return Collections.emptyList();
        }
        synchronized (lock) {
            if (latest == null
                    || distanceMeters(latest.center, amapLocation) > QUERY_RADIUS_METERS * 2.0) {
                return Collections.emptyList();
            }
            return latest.roads;
        }
    }

    public void close() {
        synchronized (lock) {
            closed = true;
            latest = null;
        }
        executor.shutdownNow();
        synchronized (assetLock) {
            for (ProvinceAsset asset : openAssets.values()) {
                asset.close();
            }
            openAssets.clear();
        }
    }

    private void load(NaviLatLng amapLocation) {
        try {
            List<Road> roads;
            synchronized (assetLock) {
                roads = loadNearbyRoads(amapLocation);
            }
            synchronized (lock) {
                if (!closed) {
                    latest = new Snapshot(amapLocation, System.currentTimeMillis(), roads);
                    nextRequestAllowedAtMs = 0L;
                }
            }
            Log.d(TAG, "Loaded " + roads.size() + " nearby roads");
        } catch (IOException | JSONException error) {
            Log.w(TAG, "Unable to load nearby roads", error);
            synchronized (lock) {
                if (!closed) {
                    nextRequestAllowedAtMs = System.currentTimeMillis() + FAILURE_RETRY_DELAY_MS;
                }
            }
        } finally {
            synchronized (lock) {
                requestRunning = false;
            }
        }
    }

    private List<Road> loadNearbyRoads(NaviLatLng amapLocation)
            throws IOException, JSONException {
        RoadManifest activeManifest = getManifest();
        ChinaCoordinateConverter.Point center = ChinaCoordinateConverter.gcj02ToWgs84(
                amapLocation.getLatitude(),
                amapLocation.getLongitude());
        double latitudeDelta = Math.toDegrees(QUERY_RADIUS_METERS / EARTH_RADIUS_METERS);
        double longitudeDelta = latitudeDelta / Math.max(
                0.2,
                Math.cos(Math.toRadians(center.latitude)));
        double minimumLongitude = center.longitude - longitudeDelta;
        double maximumLongitude = center.longitude + longitudeDelta;
        double minimumLatitude = center.latitude - latitudeDelta;
        double maximumLatitude = center.latitude + latitudeDelta;

        Map<Integer, List<Integer>> tilesByProvince = activeManifest.tilesForBounds(
                minimumLongitude,
                minimumLatitude,
                maximumLongitude,
                maximumLatitude);
        Set<Integer> neededProvinces = tilesByProvince.keySet();
        closeUnusedAssets(neededProvinces);
        Set<Integer> seenRoadIds = new HashSet<>();
        List<RoadCandidate> candidates = new ArrayList<>();
        int minimumLongitudeValue = (int)Math.floor(minimumLongitude * COORDINATE_SCALE);
        int maximumLongitudeValue = (int)Math.ceil(maximumLongitude * COORDINATE_SCALE);
        int minimumLatitudeValue = (int)Math.floor(minimumLatitude * COORDINATE_SCALE);
        int maximumLatitudeValue = (int)Math.ceil(maximumLatitude * COORDINATE_SCALE);
        int centerLongitudeValue = (int)Math.round(center.longitude * COORDINATE_SCALE);
        int centerLatitudeValue = (int)Math.round(center.latitude * COORDINATE_SCALE);
        double longitudeScale = Math.cos(Math.toRadians(center.latitude));

        for (Map.Entry<Integer, List<Integer>> entry : tilesByProvince.entrySet()) {
            ProvinceAsset asset = openProvince(entry.getKey(), activeManifest);
            for (int tileKey : entry.getValue()) {
                byte[] tile = asset.readTile(tileKey);
                if (tile != null) {
                    parseTile(
                            tile,
                            seenRoadIds,
                            candidates,
                            minimumLongitudeValue,
                            maximumLongitudeValue,
                            minimumLatitudeValue,
                            maximumLatitudeValue,
                            centerLongitudeValue,
                            centerLatitudeValue,
                            longitudeScale);
                }
            }
        }
        candidates.sort(
                Comparator.comparingDouble((RoadCandidate road) -> road.distanceSquared)
                        .thenComparingInt(road -> road.rank));
        return convertCandidates(candidates);
    }

    private RoadManifest getManifest() throws IOException, JSONException {
        if (manifest != null) {
            return manifest;
        }
        RoadDataPackageManager.PreparedPackage preparedPackage = packageManager.getPreparedPackage();
        packageDirectory = preparedPackage.directory;
        JSONObject root;
        try (InputStream input = new FileInputStream(new File(packageDirectory, "manifest.json"))) {
            root = new JSONObject(readUtf8(input));
        }
        if (root.getInt("formatVersion") != FORMAT_VERSION) {
            throw new IOException("Unsupported road manifest version");
        }
        JSONArray provinceArray = root.getJSONArray("provinces");
        String[] provinceFiles = new String[provinceArray.length()];
        for (int index = 0; index < provinceArray.length(); ++index) {
            String fileName = provinceArray.getJSONObject(index).getString("file");
            if (fileName.contains("/") || fileName.contains("\\")) {
                throw new IOException("Invalid province asset file name");
            }
            provinceFiles[index] = fileName;
        }
        String directoryFile = root.getString("tileDirectory");
        TileDirectory tileDirectory;
        try (InputStream rawInput = new FileInputStream(new File(packageDirectory, directoryFile));
             DataInputStream input = new DataInputStream(new BufferedInputStream(rawInput))) {
            tileDirectory = TileDirectory.read(input, provinceFiles.length);
        }
        if (tileDirectory.tileScale != root.getInt("tileScale")
                || tileDirectory.tileYBits != root.getInt("tileYBits")) {
            throw new IOException("Road directory does not match its manifest");
        }
        manifest = new RoadManifest(
                preparedPackage.datasetVersion,
                provinceFiles,
                tileDirectory);
        return manifest;
    }

    private ProvinceAsset openProvince(int provinceIndex, RoadManifest activeManifest)
            throws IOException {
        ProvinceAsset open = openAssets.get(provinceIndex);
        if (open != null) {
            open.touch();
            return open;
        }
        String fileName = activeManifest.provinceFiles[provinceIndex];
        if (packageDirectory == null) {
            throw new IOException("Road data package directory is unavailable");
        }
        File file = new File(packageDirectory, fileName);
        if (!file.isFile()) {
            throw new IOException("Missing road file " + fileName);
        }
        ProvinceAsset asset = ProvinceAsset.open(file, activeManifest.tileDirectory.tileScale);
        openAssets.put(provinceIndex, asset);
        Log.i(TAG, "Opened road province asset " + fileName);
        return asset;
    }

    private void closeUnusedAssets(Set<Integer> neededProvinces) {
        Iterator<Map.Entry<Integer, ProvinceAsset>> iterator = openAssets.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, ProvinceAsset> entry = iterator.next();
            if (!neededProvinces.contains(entry.getKey())) {
                entry.getValue().close();
                iterator.remove();
            }
        }
    }

    private static void parseTile(
            byte[] tile,
            Set<Integer> seenRoadIds,
            List<RoadCandidate> candidates,
            int minimumLongitude,
            int maximumLongitude,
            int minimumLatitude,
            int maximumLatitude,
            int centerLongitude,
            int centerLatitude,
            double longitudeScale) throws IOException {
        ByteCursor cursor = new ByteCursor(tile);
        while (cursor.hasRemaining()) {
            int roadId = cursor.readUnsignedVarInt();
            int rank = cursor.readUnsignedByte();
            int geometryLength = cursor.readUnsignedVarInt();
            int geometryEnd = cursor.position + geometryLength;
            if (geometryLength < 1 || geometryEnd < cursor.position || geometryEnd > tile.length) {
                throw new IOException("Invalid road geometry length");
            }
            if (!seenRoadIds.add(roadId)) {
                cursor.position = geometryEnd;
                continue;
            }
            RoadCandidate candidate = decodeRoad(
                    cursor,
                    geometryEnd,
                    rank,
                    minimumLongitude,
                    maximumLongitude,
                    minimumLatitude,
                    maximumLatitude,
                    centerLongitude,
                    centerLatitude,
                    longitudeScale);
            cursor.position = geometryEnd;
            if (candidate != null) {
                candidates.add(candidate);
            }
        }
    }

    private static RoadCandidate decodeRoad(
            ByteCursor cursor,
            int geometryEnd,
            int rank,
            int minimumLongitude,
            int maximumLongitude,
            int minimumLatitude,
            int maximumLatitude,
            int centerLongitude,
            int centerLatitude,
            double longitudeScale) throws IOException {
        int pointCount = cursor.readUnsignedVarInt();
        if (pointCount < 2 || pointCount > MAX_POINTS * 4) {
            throw new IOException("Invalid road point count");
        }
        int[] points = new int[pointCount * 2];
        int longitude = 0;
        int latitude = 0;
        int roadMinimumLongitude = Integer.MAX_VALUE;
        int roadMaximumLongitude = Integer.MIN_VALUE;
        int roadMinimumLatitude = Integer.MAX_VALUE;
        int roadMaximumLatitude = Integer.MIN_VALUE;
        double distanceSquared = Double.MAX_VALUE;
        for (int index = 0; index < pointCount; ++index) {
            longitude += cursor.readSignedVarInt();
            latitude += cursor.readSignedVarInt();
            points[index * 2] = longitude;
            points[index * 2 + 1] = latitude;
            roadMinimumLongitude = Math.min(roadMinimumLongitude, longitude);
            roadMaximumLongitude = Math.max(roadMaximumLongitude, longitude);
            roadMinimumLatitude = Math.min(roadMinimumLatitude, latitude);
            roadMaximumLatitude = Math.max(roadMaximumLatitude, latitude);
            double deltaLongitude = (longitude - centerLongitude) * longitudeScale;
            double deltaLatitude = latitude - centerLatitude;
            distanceSquared = Math.min(
                    distanceSquared,
                    deltaLongitude * deltaLongitude + deltaLatitude * deltaLatitude);
        }
        if (cursor.position != geometryEnd) {
            throw new IOException("Unexpected bytes in road geometry");
        }
        if (roadMaximumLongitude < minimumLongitude || roadMinimumLongitude > maximumLongitude
                || roadMaximumLatitude < minimumLatitude || roadMinimumLatitude > maximumLatitude) {
            return null;
        }
        return new RoadCandidate(rank, distanceSquared, points);
    }

    private static List<Road> convertCandidates(List<RoadCandidate> candidates) {
        List<Road> roads = new ArrayList<>();
        int totalPoints = 0;
        for (RoadCandidate candidate : candidates) {
            int pointCount = candidate.points.length / 2;
            if (roads.size() >= MAX_WAYS || totalPoints + pointCount > MAX_POINTS) {
                continue;
            }
            List<NaviLatLng> points = new ArrayList<>(pointCount);
            for (int index = 0; index < candidate.points.length; index += 2) {
                double longitude = candidate.points[index] / (double)COORDINATE_SCALE;
                double latitude = candidate.points[index + 1] / (double)COORDINATE_SCALE;
                ChinaCoordinateConverter.Point gcj = ChinaCoordinateConverter.wgs84ToGcj02(
                        latitude,
                        longitude);
                points.add(new NaviLatLng(gcj.latitude, gcj.longitude));
            }
            roads.add(new Road(points));
            totalPoints += pointCount;
        }
        return Collections.unmodifiableList(roads);
    }

    private static String readUtf8(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) >= 0) {
            output.write(buffer, 0, count);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }

    private static boolean isFresh(Snapshot snapshot, NaviLatLng location, long now) {
        if (snapshot == null) {
            return false;
        }
        long age = now - snapshot.loadedAtMs;
        return age < MIN_REFRESH_INTERVAL_MS
                || (age < REFRESH_INTERVAL_MS
                && distanceMeters(snapshot.center, location) < REFRESH_DISTANCE_METERS);
    }

    private static double distanceMeters(NaviLatLng first, NaviLatLng second) {
        double latitudeRadians = Math.toRadians(first.getLatitude());
        double x = Math.toRadians(second.getLongitude() - first.getLongitude())
                * EARTH_RADIUS_METERS * Math.cos(latitudeRadians);
        double y = Math.toRadians(second.getLatitude() - first.getLatitude())
                * EARTH_RADIUS_METERS;
        return Math.hypot(x, y);
    }

    private static final class RoadManifest {
        final String datasetVersion;
        final String[] provinceFiles;
        final TileDirectory tileDirectory;

        RoadManifest(String datasetVersion, String[] provinceFiles, TileDirectory tileDirectory) {
            this.datasetVersion = datasetVersion;
            this.provinceFiles = provinceFiles;
            this.tileDirectory = tileDirectory;
        }

        Map<Integer, List<Integer>> tilesForBounds(
                double minimumLongitude,
                double minimumLatitude,
                double maximumLongitude,
                double maximumLatitude) {
            int minimumX = (int)Math.floor((minimumLongitude + 180.0) * tileDirectory.tileScale);
            int maximumX = (int)Math.floor((maximumLongitude + 180.0) * tileDirectory.tileScale);
            int minimumY = (int)Math.floor((minimumLatitude + 90.0) * tileDirectory.tileScale);
            int maximumY = (int)Math.floor((maximumLatitude + 90.0) * tileDirectory.tileScale);
            Map<Integer, List<Integer>> result = new LinkedHashMap<>();
            for (int x = minimumX; x <= maximumX; ++x) {
                for (int y = minimumY; y <= maximumY; ++y) {
                    int tileKey = (x << tileDirectory.tileYBits) | y;
                    int province = tileDirectory.provinceForTile(tileKey);
                    if (province >= 0) {
                        result.computeIfAbsent(province, ignored -> new ArrayList<>()).add(tileKey);
                    }
                }
            }
            return result;
        }
    }

    private static final class TileDirectory {
        final int tileScale;
        final int tileYBits;
        final int[] tileKeys;
        final byte[] provinceIndexes;

        TileDirectory(int tileScale, int tileYBits, int[] tileKeys, byte[] provinceIndexes) {
            this.tileScale = tileScale;
            this.tileYBits = tileYBits;
            this.tileKeys = tileKeys;
            this.provinceIndexes = provinceIndexes;
        }

        static TileDirectory read(DataInputStream input, int provinceCount) throws IOException {
            byte[] magic = new byte[DIRECTORY_MAGIC.length];
            input.readFully(magic);
            if (!Arrays.equals(magic, DIRECTORY_MAGIC) || input.readInt() != FORMAT_VERSION) {
                throw new IOException("Invalid road tile directory");
            }
            int tileScale = input.readInt();
            int tileYBits = input.readInt();
            int count = input.readInt();
            if (tileScale <= 0 || tileYBits <= 0 || tileYBits >= 31
                    || count < 0 || count > 10_000_000) {
                throw new IOException("Invalid road tile directory header");
            }
            int[] tileKeys = new int[count];
            byte[] provinceIndexes = new byte[count];
            int previousKey = -1;
            for (int index = 0; index < count; ++index) {
                int tileKey = input.readInt();
                int provinceIndex = input.readUnsignedByte();
                if (tileKey <= previousKey || provinceIndex >= provinceCount) {
                    throw new IOException("Invalid road tile directory entry");
                }
                tileKeys[index] = tileKey;
                provinceIndexes[index] = (byte)provinceIndex;
                previousKey = tileKey;
            }
            if (input.read() >= 0) {
                throw new IOException("Unexpected bytes after road tile directory");
            }
            return new TileDirectory(tileScale, tileYBits, tileKeys, provinceIndexes);
        }

        int provinceForTile(int tileKey) {
            int index = Arrays.binarySearch(tileKeys, tileKey);
            return index < 0 ? -1 : provinceIndexes[index] & 0xFF;
        }
    }

    private static final class ProvinceAsset {
        final File file;
        final RandomAccessFile input;
        final int[] tileKeys;
        final long[] offsets;
        final int[] compressedLengths;
        final int[] rawLengths;

        ProvinceAsset(
                File file,
                RandomAccessFile input,
                int[] tileKeys,
                long[] offsets,
                int[] compressedLengths,
                int[] rawLengths) {
            this.file = file;
            this.input = input;
            this.tileKeys = tileKeys;
            this.offsets = offsets;
            this.compressedLengths = compressedLengths;
            this.rawLengths = rawLengths;
        }

        static ProvinceAsset open(File file, int expectedTileScale) throws IOException {
            RandomAccessFile input = new RandomAccessFile(file, "r");
            try {
                byte[] magic = new byte[ROAD_MAGIC.length];
                input.readFully(magic);
                int version = input.readInt();
                int tileScale = input.readInt();
                int count = input.readInt();
                int indexEntryBytes = input.readInt();
                long indexOffset = input.readLong();
                if (!Arrays.equals(magic, ROAD_MAGIC)
                        || version != FORMAT_VERSION
                        || tileScale != expectedTileScale
                        || count < 0
                        || indexEntryBytes != ROAD_INDEX_ENTRY_BYTES
                        || indexOffset < ROAD_HEADER_BYTES
                        || indexOffset + (long)count * ROAD_INDEX_ENTRY_BYTES > input.length()) {
                    throw new IOException("Invalid province road asset " + file.getName());
                }
                int[] tileKeys = new int[count];
                long[] offsets = new long[count];
                int[] compressedLengths = new int[count];
                int[] rawLengths = new int[count];
                input.seek(indexOffset);
                int previousKey = -1;
                for (int index = 0; index < count; ++index) {
                    int tileKey = input.readInt();
                    long offset = input.readLong();
                    int compressedLength = input.readInt();
                    int rawLength = input.readInt();
                    if (tileKey <= previousKey
                            || offset < ROAD_HEADER_BYTES
                            || compressedLength <= 0
                            || rawLength <= 0
                            || offset + compressedLength > indexOffset) {
                        throw new IOException("Invalid province road index");
                    }
                    tileKeys[index] = tileKey;
                    offsets[index] = offset;
                    compressedLengths[index] = compressedLength;
                    rawLengths[index] = rawLength;
                    previousKey = tileKey;
                }
                ProvinceAsset asset = new ProvinceAsset(
                        file,
                        input,
                        tileKeys,
                        offsets,
                        compressedLengths,
                        rawLengths);
                asset.touch();
                return asset;
            } catch (IOException | RuntimeException error) {
                input.close();
                throw error;
            }
        }

        byte[] readTile(int tileKey) throws IOException {
            int index = Arrays.binarySearch(tileKeys, tileKey);
            if (index < 0) {
                return null;
            }
            byte[] compressed = new byte[compressedLengths[index]];
            input.seek(offsets[index]);
            input.readFully(compressed);
            byte[] raw = new byte[rawLengths[index]];
            Inflater inflater = new Inflater();
            try {
                inflater.setInput(compressed);
                int total = 0;
                while (!inflater.finished() && total < raw.length) {
                    int count = inflater.inflate(raw, total, raw.length - total);
                    if (count == 0) {
                        break;
                    }
                    total += count;
                }
                if (!inflater.finished() || total != raw.length) {
                    throw new IOException("Invalid compressed road tile");
                }
            } catch (DataFormatException error) {
                throw new IOException("Unable to decompress road tile", error);
            } finally {
                inflater.end();
            }
            touch();
            return raw;
        }

        void touch() {
            file.setLastModified(System.currentTimeMillis());
        }

        void close() {
            try {
                input.close();
            } catch (IOException ignored) {
                // The repository is already closing; no recovery is possible here.
            }
        }
    }

    private static final class ByteCursor {
        final byte[] data;
        int position;

        ByteCursor(byte[] data) {
            this.data = data;
        }

        boolean hasRemaining() {
            return position < data.length;
        }

        int readUnsignedByte() throws EOFException {
            if (position >= data.length) {
                throw new EOFException("Truncated road tile");
            }
            return data[position++] & 0xFF;
        }

        int readUnsignedVarInt() throws IOException {
            int value = 0;
            for (int shift = 0; shift <= 28; shift += 7) {
                int next = readUnsignedByte();
                value |= (next & 0x7F) << shift;
                if ((next & 0x80) == 0) {
                    return value;
                }
            }
            throw new IOException("Road varint is too long");
        }

        int readSignedVarInt() throws IOException {
            int encoded = readUnsignedVarInt();
            return (encoded >>> 1) ^ -(encoded & 1);
        }
    }

    private static final class RoadCandidate {
        final int rank;
        final double distanceSquared;
        final int[] points;

        RoadCandidate(int rank, double distanceSquared, int[] points) {
            this.rank = rank;
            this.distanceSquared = distanceSquared;
            this.points = points;
        }
    }

    private static final class Snapshot {
        final NaviLatLng center;
        final long loadedAtMs;
        final List<Road> roads;

        Snapshot(NaviLatLng center, long loadedAtMs, List<Road> roads) {
            this.center = new NaviLatLng(center.getLatitude(), center.getLongitude());
            this.loadedAtMs = loadedAtMs;
            this.roads = roads;
        }
    }
}
