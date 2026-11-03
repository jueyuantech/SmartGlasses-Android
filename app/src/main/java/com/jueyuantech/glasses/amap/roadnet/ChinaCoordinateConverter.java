package com.jueyuantech.glasses.amap.roadnet;

/** Converts coordinates between WGS-84 and AMap GCJ-02. */
public final class ChinaCoordinateConverter {
    private static final double SEMI_MAJOR_AXIS = 6_378_245.0;
    private static final double ECCENTRICITY_SQUARED = 0.00669342162296594323;

    /** One latitude/longitude coordinate. */
    public static final class Point {
        public final double latitude;
        public final double longitude;

        public Point(double latitude, double longitude) {
            this.latitude = latitude;
            this.longitude = longitude;
        }
    }

    private ChinaCoordinateConverter() {}

    public static Point wgs84ToGcj02(double latitude, double longitude) {
        if (outsideChina(latitude, longitude)) {
            return new Point(latitude, longitude);
        }
        Point offset = offset(latitude, longitude);
        return new Point(latitude + offset.latitude, longitude + offset.longitude);
    }

    public static Point gcj02ToWgs84(double latitude, double longitude) {
        if (outsideChina(latitude, longitude)) {
            return new Point(latitude, longitude);
        }
        double estimatedLatitude = latitude;
        double estimatedLongitude = longitude;
        for (int i = 0; i < 4; ++i) {
            Point converted = wgs84ToGcj02(estimatedLatitude, estimatedLongitude);
            estimatedLatitude -= converted.latitude - latitude;
            estimatedLongitude -= converted.longitude - longitude;
        }
        return new Point(estimatedLatitude, estimatedLongitude);
    }

    private static boolean outsideChina(double latitude, double longitude) {
        return longitude < 72.004 || longitude > 137.8347
                || latitude < 0.8293 || latitude > 55.8271;
    }

    private static Point offset(double latitude, double longitude) {
        double x = longitude - 105.0;
        double y = latitude - 35.0;
        double latitudeOffset = transformLatitude(x, y);
        double longitudeOffset = transformLongitude(x, y);
        double latitudeRadians = Math.toRadians(latitude);
        double sine = Math.sin(latitudeRadians);
        double magic = 1.0 - ECCENTRICITY_SQUARED * sine * sine;
        double squareRoot = Math.sqrt(magic);
        latitudeOffset = latitudeOffset * 180.0
                / ((SEMI_MAJOR_AXIS * (1.0 - ECCENTRICITY_SQUARED))
                / (magic * squareRoot) * Math.PI);
        longitudeOffset = longitudeOffset * 180.0
                / (SEMI_MAJOR_AXIS / squareRoot * Math.cos(latitudeRadians) * Math.PI);
        return new Point(latitudeOffset, longitudeOffset);
    }

    private static double transformLatitude(double x, double y) {
        double result = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y
                + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
        result += (20.0 * Math.sin(6.0 * x * Math.PI)
                + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        result += (20.0 * Math.sin(y * Math.PI)
                + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
        result += (160.0 * Math.sin(y / 12.0 * Math.PI)
                + 320.0 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
        return result;
    }

    private static double transformLongitude(double x, double y) {
        double result = 300.0 + x + 2.0 * y + 0.1 * x * x
                + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
        result += (20.0 * Math.sin(6.0 * x * Math.PI)
                + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        result += (20.0 * Math.sin(x * Math.PI)
                + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
        result += (150.0 * Math.sin(x / 12.0 * Math.PI)
                + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
        return result;
    }
}
