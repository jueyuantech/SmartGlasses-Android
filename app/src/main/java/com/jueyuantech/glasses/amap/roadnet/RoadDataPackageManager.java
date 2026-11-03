package com.jueyuantech.glasses.amap.roadnet;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 管理增强导航使用的本地路网资源包。
 * 资源准备完成前，增强模式不得发送 setMap。
 */
public final class RoadDataPackageManager {
    private static final String TAG = "RoadDataPackage";
    private static final String STORAGE_ROOT = "roadnet";
    private static final String READY_FILE_NAME = ".ready";
    private static final String STAGING_SUFFIX = ".staging";
    private static final String STAGING_DIRECTORY_NAME = "incoming" + STAGING_SUFFIX;
    private static final byte[] ROAD_MAGIC = "DPROADS1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] DIRECTORY_MAGIC = "DPTILES1".getBytes(StandardCharsets.US_ASCII);
    private static final int FORMAT_VERSION = 1;

    public static final class ValidationResult {
        public final boolean ready;
        public final String datasetVersion;
        public final String message;

        ValidationResult(boolean ready, String datasetVersion, String message) {
            this.ready = ready;
            this.datasetVersion = datasetVersion;
            this.message = message;
        }
    }

    public static final class PreparedPackage {
        public final File directory;
        public final String datasetVersion;

        PreparedPackage(File directory, String datasetVersion) {
            this.directory = directory;
            this.datasetVersion = datasetVersion;
        }
    }

    private static final class PackageManifest {
        final String datasetVersion;
        final String tileDirectory;
        final int tileScale;
        final int tileYBits;
        final LinkedHashMap<String, Long> roadFiles;

        PackageManifest(String datasetVersion,
                        String tileDirectory,
                        int tileScale,
                        int tileYBits,
                        LinkedHashMap<String, Long> roadFiles) {
            this.datasetVersion = datasetVersion;
            this.tileDirectory = tileDirectory;
            this.tileScale = tileScale;
            this.tileYBits = tileYBits;
            this.roadFiles = roadFiles;
        }
    }

    private final Context context;

    public RoadDataPackageManager(Context context) {
        this.context = context.getApplicationContext();
    }

    public synchronized ValidationResult validateInstalledPackage() {
        try {
            File installedDirectory = findInstalledReadyPackageDirectory();
            if (installedDirectory == null) {
                return new ValidationResult(false, null, "本地地图数据不存在");
            }
            return validatePreparedDirectory(installedDirectory, true);
        } catch (IOException | JSONException error) {
            Log.w(TAG, "Unable to validate installed road package", error);
            return new ValidationResult(false, null, error.getMessage());
        }
    }

    public synchronized String getInstalledDatasetVersion() throws IOException, JSONException {
        ValidationResult validation = validateInstalledPackage();
        return validation.ready ? validation.datasetVersion : null;
    }

    public synchronized File getPreparedPackageDirectory() throws IOException, JSONException {
        return getPreparedPackage().directory;
    }

    public synchronized PreparedPackage getPreparedPackage() throws IOException, JSONException {
        File installedDirectory = findInstalledReadyPackageDirectory();
        if (installedDirectory == null) {
            throw new IOException("本地地图数据不存在");
        }
        ValidationResult validation = validatePreparedDirectory(installedDirectory, true);
        if (!validation.ready) {
            throw new IOException(validation.message == null
                    ? "本地地图数据未准备完成"
                    : validation.message);
        }
        return new PreparedPackage(installedDirectory, validation.datasetVersion);
    }

    public synchronized void installFromZip(File zipFile) throws IOException, JSONException {
        if (zipFile == null || !zipFile.isFile()) {
            throw new IOException("本地地图压缩包不存在");
        }
        Log.i(TAG, "installFromZip: start, zipFile=" + zipFile.getAbsolutePath()
                + ", size=" + zipFile.length());

        File rootDirectory = new File(context.getFilesDir(), STORAGE_ROOT);
        if (!rootDirectory.isDirectory() && !rootDirectory.mkdirs()) {
            throw new IOException("Unable to create road storage directory");
        }
        File stagingDirectory = new File(rootDirectory, STAGING_DIRECTORY_NAME);
        deleteRecursively(stagingDirectory);
        if (!stagingDirectory.mkdirs()) {
            throw new IOException("Unable to create staging directory");
        }
        try {
            unzipFilePackage(zipFile, stagingDirectory);
            ValidationResult validation = validatePreparedDirectory(stagingDirectory, false);
            if (!validation.ready) {
                throw new IOException(validation.message);
            }
            String datasetVersion = validation.datasetVersion;
            if (datasetVersion == null || datasetVersion.trim().isEmpty()) {
                throw new IOException("缺少地图版本信息");
            }
            File targetDirectory = new File(rootDirectory, datasetVersion);
            writeReadyMarker(stagingDirectory, datasetVersion);
            deleteRecursively(targetDirectory);
            if (!stagingDirectory.renameTo(targetDirectory)) {
                throw new IOException("Unable to publish prepared road package");
            }
            cleanupOtherVersions(rootDirectory, datasetVersion);
            Log.i(TAG, "Prepared road package " + datasetVersion);
        } catch (IOException | JSONException error) {
            deleteRecursively(stagingDirectory);
            throw error;
        }
    }

    private ValidationResult validatePreparedDirectory(File directory,
                                                       boolean requireReadyMarker)
            throws IOException, JSONException {
        if (!directory.isDirectory()) {
            return new ValidationResult(false, null, "本地地图数据不存在");
        }
        if (requireReadyMarker && !new File(directory, READY_FILE_NAME).isFile()) {
            return new ValidationResult(false, null, "本地地图数据未准备完成");
        }

        File localManifestFile = new File(directory, "manifest.json");
        if (!localManifestFile.isFile()) {
            return new ValidationResult(false, null, "缺少本地地图清单");
        }
        PackageManifest localManifest;
        try (InputStream input = new FileInputStream(localManifestFile)) {
            localManifest = readManifest(input);
        }

        File tileDirectory = new File(directory, localManifest.tileDirectory);
        if (!tileDirectory.isFile()) {
            return new ValidationResult(false, localManifest.datasetVersion, "缺少本地路网索引");
        }
        validateTileDirectoryHeader(tileDirectory, localManifest.tileScale, localManifest.tileYBits);

        for (Map.Entry<String, Long> entry : localManifest.roadFiles.entrySet()) {
            File roadFile = new File(directory, entry.getKey());
            if (!roadFile.isFile()) {
                return new ValidationResult(false, localManifest.datasetVersion, "缺少路网文件 " + entry.getKey());
            }
            if (roadFile.length() != entry.getValue()) {
                return new ValidationResult(false, localManifest.datasetVersion, "路网文件大小不匹配 " + entry.getKey());
            }
            validateRoadFileHeader(roadFile, localManifest.tileScale);
        }
        return new ValidationResult(true, localManifest.datasetVersion, null);
    }

    private void unzipFilePackage(File zipFile, File stagingDirectory) throws IOException {
        try (InputStream rawInput = new BufferedInputStream(new FileInputStream(zipFile))) {
            unzipPackage(rawInput, stagingDirectory);
        }
    }

    private void unzipPackage(InputStream rawInput, File stagingDirectory) throws IOException {
        try (ZipInputStream zipInput = new ZipInputStream(rawInput)) {
            ZipEntry entry;
            byte[] buffer = new byte[64 * 1024];
            while ((entry = zipInput.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                File destination = resolveZipEntry(stagingDirectory, entry.getName());
                File parent = destination.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException("Unable to create directory for " + entry.getName());
                }
                try (FileOutputStream fileOutput = new FileOutputStream(destination);
                     BufferedOutputStream output = new BufferedOutputStream(fileOutput)) {
                    int count;
                    while ((count = zipInput.read(buffer)) >= 0) {
                        output.write(buffer, 0, count);
                    }
                    output.flush();
                    fileOutput.getFD().sync();
                }
            }
        }
    }

    private File findInstalledReadyPackageDirectory() {
        File rootDirectory = new File(context.getFilesDir(), STORAGE_ROOT);
        File[] children = rootDirectory.listFiles(File::isDirectory);
        if (children == null || children.length == 0) {
            return null;
        }
        Arrays.sort(children, Comparator.comparingLong(File::lastModified).reversed());
        for (File child : children) {
            if (child.getName().endsWith(STAGING_SUFFIX)) {
                continue;
            }
            if (new File(child, READY_FILE_NAME).isFile()) {
                return child;
            }
        }
        return null;
    }

    private static File resolveZipEntry(File rootDirectory, String entryName) throws IOException {
        File destination = new File(rootDirectory, entryName);
        String rootPath = rootDirectory.getCanonicalPath() + File.separator;
        String destinationPath = destination.getCanonicalPath();
        if (!destinationPath.startsWith(rootPath)) {
            throw new IOException("Illegal zip entry path");
        }
        return destination;
    }

    private void writeReadyMarker(File directory, String datasetVersion) throws IOException {
        JSONObject ready = new JSONObject();
        try {
            ready.put("datasetVersion", datasetVersion);
            ready.put("preparedAt", System.currentTimeMillis());
        } catch (JSONException error) {
            throw new IOException("Unable to create ready marker", error);
        }
        File readyFile = new File(directory, READY_FILE_NAME);
        try (FileOutputStream output = new FileOutputStream(readyFile, false)) {
            output.write(ready.toString().getBytes(StandardCharsets.UTF_8));
            output.getFD().sync();
        }
    }

    private void cleanupOtherVersions(File rootDirectory, String keepDirectoryName) {
        File[] children = rootDirectory.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (!child.getName().equals(keepDirectoryName)) {
                deleteRecursively(child);
            }
        }
    }

    private static PackageManifest readManifest(InputStream input) throws IOException, JSONException {
        JSONObject root = new JSONObject(readUtf8(input));
        if (root.getInt("formatVersion") != FORMAT_VERSION) {
            throw new IOException("Unsupported road manifest version");
        }
        JSONArray provinces = root.getJSONArray("provinces");
        LinkedHashMap<String, Long> roadFiles = new LinkedHashMap<>();
        for (int index = 0; index < provinces.length(); ++index) {
            JSONObject province = provinces.getJSONObject(index);
            String fileName = province.getString("file");
            if (fileName.contains("/") || fileName.contains("\\")) {
                throw new IOException("Invalid province file name");
            }
            roadFiles.put(fileName, province.getLong("bytes"));
        }
        return new PackageManifest(
                root.getString("datasetVersion"),
                root.getString("tileDirectory"),
                root.getInt("tileScale"),
                root.getInt("tileYBits"),
                roadFiles);
    }

    private static void validateTileDirectoryHeader(File file,
                                                    int expectedTileScale,
                                                    int expectedTileYBits) throws IOException {
        try (DataInputStream input = new DataInputStream(
                new BufferedInputStream(new FileInputStream(file)))) {
            byte[] magic = new byte[DIRECTORY_MAGIC.length];
            input.readFully(magic);
            if (!matches(magic, DIRECTORY_MAGIC)
                    || input.readInt() != FORMAT_VERSION
                    || input.readInt() != expectedTileScale
                    || input.readInt() != expectedTileYBits) {
                throw new IOException("Invalid road tile directory");
            }
        }
    }

    private static void validateRoadFileHeader(File file, int expectedTileScale) throws IOException {
        try (DataInputStream input = new DataInputStream(
                new BufferedInputStream(new FileInputStream(file)))) {
            byte[] magic = new byte[ROAD_MAGIC.length];
            input.readFully(magic);
            if (!matches(magic, ROAD_MAGIC)
                    || input.readInt() != FORMAT_VERSION
                    || input.readInt() != expectedTileScale) {
                throw new IOException("Invalid road file " + file.getName());
            }
        }
    }

    private static boolean matches(byte[] first, byte[] second) {
        if (first.length != second.length) {
            return false;
        }
        for (int index = 0; index < first.length; ++index) {
            if (first[index] != second[index]) {
                return false;
            }
        }
        return true;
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

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        if (!file.delete()) {
            Log.w(TAG, "Unable to delete " + file.getAbsolutePath());
        }
    }
}
