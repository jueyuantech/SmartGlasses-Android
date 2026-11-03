package com.jueyuantech.glasses.amap.sync;

/** 导航文字格式，与既有展示保持一致。 */
final class NavTextFormatter {
    private NavTextFormatter() {
    }

    /** 距离：1 公里以内用米，100 公里以内保留 1 位小数，更远取整。 */
    static String formatDistance(int meters) {
        if (meters < 1000) {
            return meters + "米";
        } else if (meters < 1000 * 100) {
            double kilometers = meters / 1000.0;
            return String.format("%.1f公里", kilometers);
        } else {
            int kilometers = meters / 1000;
            return kilometers + "公里";
        }
    }

    /**
     * 时长：1小时30分钟 / 45分钟 / 1分钟 / 0分钟。
     *
     * @param totalSeconds 总秒数
     */
    static String formatTimeFromSeconds(int totalSeconds) {
        if (totalSeconds <= 0) {
            return "0分钟";
        }

        int hours = totalSeconds / 3600;
        int minutes = (totalSeconds % 3600) / 60;

        // 不到1分钟的，显示为1分钟
        if (hours == 0 && minutes == 0) {
            return "1分钟";
        }

        StringBuilder result = new StringBuilder();
        if (hours > 0) {
            result.append(hours).append("小时");
        }
        if (minutes > 0 || hours > 0) {
            result.append(minutes).append("分钟");
        }

        return result.toString();
    }

    /** 速度：保留 1 位小数。 */
    static String formatSpeed(float speedKmh) {
        return String.format("%.1f", Math.max(0f, speedKmh)) + " km/h";
    }
}
