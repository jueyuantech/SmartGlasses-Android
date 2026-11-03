package com.jueyuantech.glasses.scene.prompter;

import com.jueyuantech.glasses.util.MmkvUtil;

import org.mozilla.universalchardet.UniversalDetector;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class PrompterProUtils {
    private static final boolean SHOW_REMOTE_ONLY_FILES = false;
    private static final long IMPORT_FILE_SIZE_LIMIT_BYTES = 30L * 1024L;
    private static final int[] AUTO_CHARS_PER_MINUTE = new int[]{150, 200, 250, 300, 400};//匀速提词速度档：字/分钟。
    private static final String FALLBACK_CHARSET_NAME = "GB18030";

    private PrompterProUtils() {
    }

    private static final String MMKV_KEY_FONT_LEVEL = "prompterProFontLevel";
    private static final String MMKV_KEY_MODE = "prompterProMode";
    private static final String MMKV_KEY_AUTO_PAGE_SPEED_LEVEL = "prompterProAutoPageSpeedLevel";
    private static final String MMKV_KEY_FOLLOW_HIGHLIGHT_LINES = "prompterProFollowHighlightLines";
    private static final String MMKV_KEY_FOLLOW_HIGHLIGHT_POSITION = "prompterProFollowHighlightPosition";
    private static final String MMKV_KEY_FOLLOW_BACK_WINDOW_LEVEL = "prompterProFollowBackWindowLevel";
    private static final String MMKV_KEY_FOLLOW_FWD_WINDOW_LEVEL = "prompterProFollowFwdWindowLevel";

    public static final int FOLLOW_POSITION_TOP = 0;
    public static final int FOLLOW_POSITION_CENTER = 1;
    public static final int FOLLOW_POSITION_BOTTOM = 2;

    static final int[] FOLLOW_BACK_WINDOW_VALUES = new int[]{0, 50, 100};
    static final int[] FOLLOW_FWD_WINDOW_VALUES = new int[]{50, 100, 150, 200, 250};
    static final int FOLLOW_BACK_WINDOW_DEFAULT_LEVEL = 2;
    static final int FOLLOW_FWD_WINDOW_DEFAULT_LEVEL = 4;

    public static final int FONT_LEVEL_MIN = 0;
    public static final int FONT_LEVEL_MAX = 4;

    public static int clampInt(int v, int min, int max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }

    public static int getFontLevel() {
        if (!MmkvUtil.hasKey(MMKV_KEY_FONT_LEVEL)) {
            MmkvUtil.encode(MMKV_KEY_FONT_LEVEL, 1);
            return 1;
        }
        return clampInt(MmkvUtil.decodeInt(MMKV_KEY_FONT_LEVEL), FONT_LEVEL_MIN, FONT_LEVEL_MAX);
    }

    public static void setFontLevel(int level) {
        MmkvUtil.encode(MMKV_KEY_FONT_LEVEL, clampInt(level, FONT_LEVEL_MIN, FONT_LEVEL_MAX));
    }

    public static int getMode() {
        if (!MmkvUtil.hasKey(MMKV_KEY_MODE)) {
            MmkvUtil.encode(MMKV_KEY_MODE, 0);
            return 0;
        }
        return clampInt(MmkvUtil.decodeInt(MMKV_KEY_MODE), 0, 2);
    }

    public static void setMode(int mode) {
        MmkvUtil.encode(MMKV_KEY_MODE, clampInt(mode, 0, 2));
    }

    public static boolean shouldShowRemoteOnlyFiles() {
        return SHOW_REMOTE_ONLY_FILES;
    }

    public static long getImportFileSizeLimitBytes() {
        return IMPORT_FILE_SIZE_LIMIT_BYTES;
    }

    public static int getImportFileSizeLimitKb() {
        return (int) (IMPORT_FILE_SIZE_LIMIT_BYTES / 1024L);
    }

    public static int getAutoPageSpeedLevelCount() {
        return AUTO_CHARS_PER_MINUTE.length;
    }

    public static int getAutoPageSpeedLevel() {
        int maxLevel = Math.max(0, AUTO_CHARS_PER_MINUTE.length - 1);
        if (!MmkvUtil.hasKey(MMKV_KEY_AUTO_PAGE_SPEED_LEVEL)) {
            int defaultLevel = maxLevel >= 2 ? 2 : maxLevel;
            MmkvUtil.encode(MMKV_KEY_AUTO_PAGE_SPEED_LEVEL, defaultLevel);
            return defaultLevel;
        }
        return clampInt(MmkvUtil.decodeInt(MMKV_KEY_AUTO_PAGE_SPEED_LEVEL), 0, maxLevel);
    }

    public static void setAutoPageSpeedLevel(int level) {
        MmkvUtil.encode(MMKV_KEY_AUTO_PAGE_SPEED_LEVEL,
                clampInt(level, 0, Math.max(0, AUTO_CHARS_PER_MINUTE.length - 1)));
    }

    public static int getAutoCharsPerMinute() {
        return getAutoCharsPerMinuteForLevel(getAutoPageSpeedLevel());
    }

    public static int getAutoCharsPerMinuteForLevel(int level) {
        int safeLevel = clampInt(level, 0, Math.max(0, AUTO_CHARS_PER_MINUTE.length - 1));
        return AUTO_CHARS_PER_MINUTE[safeLevel];
    }

    public static int getFollowHighlightLines() {
        if (!MmkvUtil.hasKey(MMKV_KEY_FOLLOW_HIGHLIGHT_LINES)) {
            MmkvUtil.encode(MMKV_KEY_FOLLOW_HIGHLIGHT_LINES, 3);
            return 3;
        }
        return clampInt(MmkvUtil.decodeInt(MMKV_KEY_FOLLOW_HIGHLIGHT_LINES), 2, 4);
    }

    public static void setFollowHighlightLines(int lines) {
        MmkvUtil.encode(MMKV_KEY_FOLLOW_HIGHLIGHT_LINES, clampInt(lines, 2, 4));
    }

    public static int getFollowHighlightPosition() {
        if (!MmkvUtil.hasKey(MMKV_KEY_FOLLOW_HIGHLIGHT_POSITION)) {
            MmkvUtil.encode(MMKV_KEY_FOLLOW_HIGHLIGHT_POSITION, FOLLOW_POSITION_CENTER);
            return FOLLOW_POSITION_CENTER;
        }
        return clampInt(MmkvUtil.decodeInt(MMKV_KEY_FOLLOW_HIGHLIGHT_POSITION), FOLLOW_POSITION_TOP, FOLLOW_POSITION_BOTTOM);
    }

    public static void setFollowHighlightPosition(int position) {
        MmkvUtil.encode(MMKV_KEY_FOLLOW_HIGHLIGHT_POSITION, clampInt(position, FOLLOW_POSITION_TOP, FOLLOW_POSITION_BOTTOM));
    }

    public static int getFollowBackWindowLevelCount() {
        return FOLLOW_BACK_WINDOW_VALUES.length;
    }

    public static int getFollowBackWindowLevel() {
        int maxLevel = Math.max(0, FOLLOW_BACK_WINDOW_VALUES.length - 1);
        if (!MmkvUtil.hasKey(MMKV_KEY_FOLLOW_BACK_WINDOW_LEVEL)) {
            int defaultLevel = clampInt(FOLLOW_BACK_WINDOW_DEFAULT_LEVEL, 0, maxLevel);
            MmkvUtil.encode(MMKV_KEY_FOLLOW_BACK_WINDOW_LEVEL, defaultLevel);
            return defaultLevel;
        }
        return clampInt(MmkvUtil.decodeInt(MMKV_KEY_FOLLOW_BACK_WINDOW_LEVEL), 0, maxLevel);
    }

    public static void setFollowBackWindowLevel(int level) {
        int maxLevel = Math.max(0, FOLLOW_BACK_WINDOW_VALUES.length - 1);
        MmkvUtil.encode(MMKV_KEY_FOLLOW_BACK_WINDOW_LEVEL, clampInt(level, 0, maxLevel));
    }

    public static int getFollowBackWindowValue() {
        int level = getFollowBackWindowLevel();
        return FOLLOW_BACK_WINDOW_VALUES[level];
    }

    public static String getFollowBackWindowLabel(int level) {
        int safeLevel = clampInt(level, 0, Math.max(0, FOLLOW_BACK_WINDOW_VALUES.length - 1));
        return FOLLOW_BACK_WINDOW_VALUES[safeLevel] + "";
    }

    public static int getFollowFwdWindowLevelCount() {
        return FOLLOW_FWD_WINDOW_VALUES.length;
    }

    public static int getFollowFwdWindowLevel() {
        int maxLevel = Math.max(0, FOLLOW_FWD_WINDOW_VALUES.length - 1);
        if (!MmkvUtil.hasKey(MMKV_KEY_FOLLOW_FWD_WINDOW_LEVEL)) {
            int defaultLevel = clampInt(FOLLOW_FWD_WINDOW_DEFAULT_LEVEL, 0, maxLevel);
            MmkvUtil.encode(MMKV_KEY_FOLLOW_FWD_WINDOW_LEVEL, defaultLevel);
            return defaultLevel;
        }
        return clampInt(MmkvUtil.decodeInt(MMKV_KEY_FOLLOW_FWD_WINDOW_LEVEL), 0, maxLevel);
    }

    public static void setFollowFwdWindowLevel(int level) {
        int maxLevel = Math.max(0, FOLLOW_FWD_WINDOW_VALUES.length - 1);
        MmkvUtil.encode(MMKV_KEY_FOLLOW_FWD_WINDOW_LEVEL, clampInt(level, 0, maxLevel));
    }

    public static int getFollowFwdWindowValue() {
        int level = getFollowFwdWindowLevel();
        return FOLLOW_FWD_WINDOW_VALUES[level];
    }

    public static String getFollowFwdWindowLabel(int level) {
        int safeLevel = clampInt(level, 0, Math.max(0, FOLLOW_FWD_WINDOW_VALUES.length - 1));
        return FOLLOW_FWD_WINDOW_VALUES[safeLevel] + "";
    }

    public static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }

    public static String sanitizeFileName(String input) {
        String s = safeTrim(input);
        if (s.isEmpty()) return "";
        s = s.replaceAll("[\\\\/:*?\"<>|\\n\\r\\t]", "_");
        s = s.replaceAll("\\s+", " ");
        return safeTrim(s);
    }

    public static String generateDefaultFileName() {
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        return "prompter_" + ts + ".txt";
    }

    public static File resolveNameConflict(File target) {
        if (target == null) return null;
        if (!target.exists()) return target;
        String name = target.getName();
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 1; i <= 999; i++) {
            File candidate = new File(target.getParentFile(), base + "(" + i + ")" + ext);
            if (!candidate.exists()) return candidate;
        }
        return target;
    }

    public static String readUtf8Text(String filePath) {
        if (filePath == null || filePath.isEmpty()) return null;
        return readUtf8Text(new File(filePath));
    }

    public static String readUtf8Text(File file) {
        if (file == null || !file.exists() || !file.isFile()) return null;
        try (FileInputStream fis = new FileInputStream(file)) {
            return decodeTextBytes(readAllBytes(fis));
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String readFirstLineUtf8(File file) {
        if (file == null || !file.exists() || !file.isFile()) return "";
        String text = readUtf8Text(file);
        if (text == null || text.isEmpty()) return "";
        int idx = text.indexOf('\n');
        if (idx < 0) idx = text.indexOf('\r');
        if (idx < 0) return text;
        return text.substring(0, idx);
    }

    public static String normalizeLineBreaks(String text) {
        if (text == null || text.isEmpty()) return text == null ? "" : text;
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    public static byte[] readAllBytes(InputStream inputStream) {
        if (inputStream == null) return new byte[0];
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int len;
            while ((len = inputStream.read(buffer)) != -1) {
                baos.write(buffer, 0, len);
            }
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return new byte[0];
        }
    }

    public static boolean writeUtf8Text(File file, String text) {
        if (file == null) return false;
        if (text == null) text = "";
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(text.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String decodeTextBytes(byte[] data) {
        if (data == null) return null;
        CharsetSpec spec = detectCharset(data);
        return decodeTextBytes(data, spec);
    }

    private static String decodeTextBytes(byte[] data, CharsetSpec spec) {
        if (data == null || spec == null || spec.charset == null) return null;
        int offset = clampInt(spec.bomOffset, 0, data.length);
        try {
            return new String(data, offset, data.length - offset, spec.charset);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static CharsetSpec detectCharset(byte[] data) {
        if (data == null || data.length == 0) {
            return new CharsetSpec(StandardCharsets.UTF_8, 0);
        }

        CharsetSpec bomSpec = detectBom(data);
        if (bomSpec != null) {
            return bomSpec;
        }

        if (canDecodeStrict(data, StandardCharsets.UTF_8, 0)) {
            return new CharsetSpec(StandardCharsets.UTF_8, 0);
        }

        Charset detected = detectWithJUniversalChardet(data);
        if (detected != null && canDecodeStrict(data, detected, 0)) {
            return new CharsetSpec(detected, 0);
        }

        Charset fallback = safeCharset(FALLBACK_CHARSET_NAME);
        if (fallback != null) {
            return new CharsetSpec(fallback, 0);
        }
        return new CharsetSpec(StandardCharsets.UTF_8, 0);
    }

    private static CharsetSpec detectBom(byte[] data) {
        if (data.length >= 3
                && (data[0] & 0xFF) == 0xEF
                && (data[1] & 0xFF) == 0xBB
                && (data[2] & 0xFF) == 0xBF) {
            return new CharsetSpec(StandardCharsets.UTF_8, 3);
        }
        if (data.length >= 2
                && (data[0] & 0xFF) == 0xFF
                && (data[1] & 0xFF) == 0xFE) {
            Charset charset = safeCharset("UTF-16LE");
            if (charset != null) {
                return new CharsetSpec(charset, 2);
            }
        }
        if (data.length >= 2
                && (data[0] & 0xFF) == 0xFE
                && (data[1] & 0xFF) == 0xFF) {
            Charset charset = safeCharset("UTF-16BE");
            if (charset != null) {
                return new CharsetSpec(charset, 2);
            }
        }
        return null;
    }

    private static Charset detectWithJUniversalChardet(byte[] data) {
        try {
            UniversalDetector detector = new UniversalDetector(null);
            detector.handleData(data, 0, data.length);
            detector.dataEnd();
            String detected = detector.getDetectedCharset();
            detector.reset();
            if (detected == null || detected.trim().isEmpty()) return null;
            return safeCharset(detected.trim());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Charset safeCharset(String charsetName) {
        if (charsetName == null || charsetName.trim().isEmpty()) return null;
        try {
            return Charset.forName(charsetName);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean canDecodeStrict(byte[] data, Charset charset, int offset) {
        if (data == null || charset == null) return false;
        try {
            CharsetDecoder decoder = charset.newDecoder();
            decoder.onMalformedInput(CodingErrorAction.REPORT);
            decoder.onUnmappableCharacter(CodingErrorAction.REPORT);
            decoder.decode(ByteBuffer.wrap(data, offset, data.length - offset));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static final class CharsetSpec {
        final Charset charset;
        final int bomOffset;

        CharsetSpec(Charset charset, int bomOffset) {
            this.charset = charset;
            this.bomOffset = bomOffset;
        }
    }
}
