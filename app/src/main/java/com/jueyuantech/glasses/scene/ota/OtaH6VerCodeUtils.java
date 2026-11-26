package com.jueyuantech.glasses.scene.ota;

/**
 * H6 产品版本串 → ver_code 数值（App 侧口径，与后台 {@code OtaH6VerCodeUtils} 保持一致）。
 *
 * <p>示例：{@code v1.7-62-g77454ff30}</p>
 * <ul>
 *   <li>按 {@code -} 分段；第 1 段去 {@code v} 后得 {@code 1.7}，主版本 {@code 1}→{@code 01}，
 *       次版本 {@code 7}→{@code 07}（均两位前补零）</li>
 *   <li>第 2 段 build {@code 62}→{@code 0062}（四位前补零）</li>
 *   <li>拼接 {@code 01070062}，数值 {@code 1070062}</li>
 * </ul>
 */
public final class OtaH6VerCodeUtils {

    /** 静默升级能力门槛：H6 固件 ≥ v2.0（含 v2.0）。 */
    public static final long SILENT_MIN_VER_CODE = 2_000_000L;

    private OtaH6VerCodeUtils() {
    }

    /**
     * 当前固件是否具备静默传输能力：解析成功且 {@code verCode >= 2.0}。
     * 解析失败（空串 / 格式异常）一律按「不支持静默」处理，落回旧检测机制。
     */
    public static boolean canSilent(String fwVer) {
        Long verCode = safeResolveVerCode(fwVer);
        return verCode != null && verCode >= SILENT_MIN_VER_CODE;
    }

    /** 解析失败（空串 / 格式异常）返回 {@code null}，不抛异常。 */
    public static Long safeResolveVerCode(String verCodeParam) {
        try {
            return resolveVerCode(verCodeParam);
        } catch (Exception e) {
            return null;
        }
    }

    /** 纯数字则直接解析；否则按 H6 版本串解析。 */
    public static Long resolveVerCode(String verCodeParam) {
        if (verCodeParam == null || verCodeParam.trim().isEmpty()) {
            throw new IllegalArgumentException("verCode不能为空");
        }
        String trimmed = verCodeParam.trim();
        if (trimmed.matches("\\d+")) {
            return Long.parseLong(trimmed);
        }
        return parseH6VersionTag(trimmed);
    }

    public static Long parseH6VersionTag(String versionTag) {
        if (versionTag == null || versionTag.trim().isEmpty()) {
            throw new IllegalArgumentException("版本串不能为空");
        }
        String[] segments = versionTag.trim().split("-");
        if (segments.length < 2) {
            throw new IllegalArgumentException("H6版本串格式错误，至少需要 major.minor-build: " + versionTag);
        }
        String versionPart = segments[0].replaceFirst("^[vV]", "");
        String[] dotParts = versionPart.split("\\.");
        if (dotParts.length < 1 || !dotParts[0].matches("\\d+")) {
            throw new IllegalArgumentException("无法解析主版本号: " + versionTag);
        }
        int major = Integer.parseInt(dotParts[0]);
        int minor = 0;
        if (dotParts.length >= 2 && dotParts[1] != null && !dotParts[1].isEmpty()) {
            if (!dotParts[1].matches("\\d+")) {
                throw new IllegalArgumentException("无法解析次版本号: " + versionTag);
            }
            minor = Integer.parseInt(dotParts[1]);
        }
        if (!segments[1].matches("\\d+")) {
            throw new IllegalArgumentException("无法解析 build 号: " + versionTag);
        }
        int build = Integer.parseInt(segments[1]);
        String digits = String.format("%02d%02d%04d", major, minor, build);
        return Long.parseLong(digits);
    }
}
