package com.jueyuantech.glasses.amap.roadnet;

import com.amap.api.navi.model.NaviLatLng;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Builds a compact north-up mini-map from the current AMap navigation path. */
public final class NavigationMiniMapEncoder {
    private static final int MAP_WIDTH = 223;
    private static final int MAP_HEIGHT = 167;
    private static final int MAP_PADDING_LEFT = 32;
    private static final int MAP_PADDING_TOP = 10;
    private static final int MAP_PADDING_RIGHT = 10;
    private static final int MAP_PADDING_BOTTOM = 18;
    private static final int MAX_SEGMENTS = 96;
    private static final int MAX_TRAVELED_SEGMENTS = 12;
    private static final int MAX_UPCOMING_SEGMENTS = 36;
    private static final int SEGMENT_ROAD = 0;
    private static final int SEGMENT_ROUTE = 1;
    private static final double BACKWARD_DISTANCE_METERS = 100.0;
    private static final double FORWARD_DISTANCE_METERS = 500.0;
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;
    private static final double MIN_RANGE_METERS = 8.0;

    /** One complete map payload ready for the device protocol. */
    public static final class Frame {
        public final int positionX;
        public final int positionY;
        public final int[][] segments;

        public Frame(int positionX, int positionY, int[][] segments) {
            this.positionX = positionX;
            this.positionY = positionY;
            this.segments = segments;
        }
    }

    /** Geographic coordinate used by the local projection and distance calculations. */
    private static final class GeoPoint {
        final double latitude;
        final double longitude;

        GeoPoint(double latitude, double longitude) {
            this.latitude = latitude;
            this.longitude = longitude;
        }
    }

    /** Point in a local east/north metric coordinate system. */
    private static final class MetricPoint {
        final double x;
        final double y;

        MetricPoint(double x, double y) {
            this.x = x;
            this.y = y;
        }
    }

    /** Quantized point in the 223x167 glasses map coordinate system. */
    private static final class ScreenPoint {
        final int x;
        final int y;

        ScreenPoint(int x, int y) {
            this.x = x;
            this.y = y;
        }
    }

    /** One line segment after projection and clipping. */
    private static final class MapSegment {
        final int type;
        final ScreenPoint start;
        final ScreenPoint end;

        MapSegment(int type, ScreenPoint start, ScreenPoint end) {
            this.type = type;
            this.start = start;
            this.end = end;
        }
    }

    /** Road segment ranked by distance from the current location. */
    private static final class RankedSegment {
        final MapSegment segment;
        final double distanceSquared;

        RankedSegment(MapSegment segment, double distanceSquared) {
            this.segment = segment;
            this.distanceSquared = distanceSquared;
        }
    }

    /** Closest point found on one source route segment. */
    private static final class RouteMatch {
        final int segmentIndex;
        final GeoPoint point;

        RouteMatch(int segmentIndex, GeoPoint point) {
            this.segmentIndex = segmentIndex;
            this.point = point;
        }
    }

    private NavigationMiniMapEncoder() {}

    public static NaviLatLng findPointAhead(List<NaviLatLng> routeCoordinates,
                                     NaviLatLng currentLocation,
                                     double distanceMeters) {
        if (routeCoordinates == null || currentLocation == null) {
            return null;
        }
        List<GeoPoint> route = copyRoute(routeCoordinates);
        if (route.size() < 2) {
            return null;
        }
        GeoPoint current = new GeoPoint(
                currentLocation.getLatitude(),
                currentLocation.getLongitude());
        RouteMatch match = findClosestRoutePoint(route, current);
        if (match == null) {
            return null;
        }
        GeoPoint cursor = match.point;
        double remaining = Math.max(0.0, distanceMeters);
        for (int i = match.segmentIndex + 1; i < route.size(); ++i) {
            GeoPoint target = route.get(i);
            double segmentDistance = distanceMeters(cursor, target);
            if (segmentDistance >= remaining && segmentDistance > 0.0) {
                GeoPoint result = interpolate(cursor, target, remaining / segmentDistance);
                return new NaviLatLng(result.latitude, result.longitude);
            }
            remaining -= segmentDistance;
            cursor = target;
        }
        return new NaviLatLng(cursor.latitude, cursor.longitude);
    }

    public static Frame encode(List<NaviLatLng> routeCoordinates,
                        NaviLatLng currentLocation,
                        List<RoadRepository.Road> nearbyRoads) {
        if (routeCoordinates == null || currentLocation == null) {
            return null;
        }
        List<GeoPoint> route = copyRoute(routeCoordinates);
        if (route.size() < 2) {
            return null;
        }
        GeoPoint current = new GeoPoint(
                currentLocation.getLatitude(),
                currentLocation.getLongitude());
        RouteMatch match = findClosestRoutePoint(route, current);
        if (match == null) {
            return null;
        }
        List<GeoPoint> window = sliceRoute(route, match);
        if (window.size() < 2) {
            return null;
        }

        Projection projection = Projection.create(window, match.point);
        ScreenPoint position = projection.project(match.point);
        int positionIndex = window.indexOf(match.point);
        if (positionIndex < 0) {
            return null;
        }
        List<ScreenPoint> traveledRoute = simplifyToLimit(
                projection.project(window.subList(0, positionIndex + 1)),
                MAX_TRAVELED_SEGMENTS + 1);
        List<ScreenPoint> upcomingRoute = simplifyToLimit(
                projection.project(window.subList(positionIndex, window.size())),
                MAX_UPCOMING_SEGMENTS + 1);
        List<MapSegment> routeSegments = new ArrayList<>(
                traveledRoute.size() + upcomingRoute.size());
        appendPolyline(routeSegments, SEGMENT_ROAD, traveledRoute);
        appendPolyline(routeSegments, SEGMENT_ROUTE, upcomingRoute);
        if (routeSegments.isEmpty()) {
            return null;
        }

        List<MapSegment> roadSegments = buildRoadSegments(
                nearbyRoads,
                projection,
                position,
                MAX_SEGMENTS - routeSegments.size());
        int[][] segments = new int[roadSegments.size() + routeSegments.size()][5];
        int segmentCount = appendSegments(segments, 0, roadSegments);
        appendSegments(segments, segmentCount, routeSegments);
        return new Frame(
                position.x,
                position.y,
                segments);
    }

    private static void appendPolyline(List<MapSegment> target,
                                       int type,
                                       List<ScreenPoint> points) {
        for (int i = 1; i < points.size(); ++i) {
            ScreenPoint start = points.get(i - 1);
            ScreenPoint end = points.get(i);
            if (start.x != end.x || start.y != end.y) {
                target.add(new MapSegment(type, start, end));
            }
        }
    }

    private static int appendSegments(int[][] target,
                                      int offset,
                                      List<MapSegment> source) {
        int index = offset;
        for (MapSegment segment : source) {
            target[index][0] = segment.type;
            target[index][1] = segment.start.x;
            target[index][2] = segment.start.y;
            target[index][3] = segment.end.x;
            target[index][4] = segment.end.y;
            ++index;
        }
        return index;
    }

    private static List<MapSegment> buildRoadSegments(List<RoadRepository.Road> roads,
                                                      Projection projection,
                                                      ScreenPoint position,
                                                      int limit) {
        if (roads == null || roads.isEmpty() || limit <= 0) {
            return Collections.emptyList();
        }
        List<RankedSegment> candidates = new ArrayList<>();
        for (RoadRepository.Road road : roads) {
            if (road == null || road.points == null || road.points.size() < 2) {
                continue;
            }
            List<ScreenPoint> points = new ArrayList<>(road.points.size());
            for (NaviLatLng coordinate : road.points) {
                points.add(projection.projectUnclamped(new GeoPoint(
                        coordinate.getLatitude(),
                        coordinate.getLongitude())));
            }
            points = simplify(points, 1.25);
            for (int i = 1; i < points.size(); ++i) {
                MapSegment clipped = clipSegment(points.get(i - 1), points.get(i));
                if (clipped == null) {
                    continue;
                }
                double midpointX = (clipped.start.x + clipped.end.x) * 0.5;
                double midpointY = (clipped.start.y + clipped.end.y) * 0.5;
                double dx = midpointX - position.x;
                double dy = midpointY - position.y;
                candidates.add(new RankedSegment(clipped, dx * dx + dy * dy));
            }
        }
        candidates.sort(Comparator.comparingDouble(candidate -> candidate.distanceSquared));
        List<MapSegment> result = new ArrayList<>(Math.min(limit, candidates.size()));
        for (RankedSegment candidate : candidates) {
            if (result.size() >= limit) {
                break;
            }
            if (!containsSegment(result, candidate.segment)) {
                result.add(candidate.segment);
            }
        }
        return result;
    }

    private static boolean containsSegment(List<MapSegment> segments, MapSegment candidate) {
        for (MapSegment segment : segments) {
            boolean sameDirection = segment.start.x == candidate.start.x
                    && segment.start.y == candidate.start.y
                    && segment.end.x == candidate.end.x
                    && segment.end.y == candidate.end.y;
            boolean oppositeDirection = segment.start.x == candidate.end.x
                    && segment.start.y == candidate.end.y
                    && segment.end.x == candidate.start.x
                    && segment.end.y == candidate.start.y;
            if (sameDirection || oppositeDirection) {
                return true;
            }
        }
        return false;
    }

    private static MapSegment clipSegment(ScreenPoint start, ScreenPoint end) {
        double dx = end.x - start.x;
        double dy = end.y - start.y;
        double[] interval = {0.0, 1.0};
        if (!clipTest(-dx, start.x, interval)
                || !clipTest(dx, MAP_WIDTH - 1.0 - start.x, interval)
                || !clipTest(-dy, start.y, interval)
                || !clipTest(dy, MAP_HEIGHT - 1.0 - start.y, interval)) {
            return null;
        }
        ScreenPoint clippedStart = new ScreenPoint(
                (int)Math.round(start.x + interval[0] * dx),
                (int)Math.round(start.y + interval[0] * dy));
        ScreenPoint clippedEnd = new ScreenPoint(
                (int)Math.round(start.x + interval[1] * dx),
                (int)Math.round(start.y + interval[1] * dy));
        if (clippedStart.x == clippedEnd.x && clippedStart.y == clippedEnd.y) {
            return null;
        }
        return new MapSegment(SEGMENT_ROAD, clippedStart, clippedEnd);
    }

    private static boolean clipTest(double denominator,
                                    double numerator,
                                    double[] interval) {
        if (denominator == 0.0) {
            return numerator >= 0.0;
        }
        double value = numerator / denominator;
        if (denominator < 0.0) {
            if (value > interval[1]) {
                return false;
            }
            interval[0] = Math.max(interval[0], value);
        } else {
            if (value < interval[0]) {
                return false;
            }
            interval[1] = Math.min(interval[1], value);
        }
        return true;
    }

    private static List<GeoPoint> copyRoute(List<NaviLatLng> source) {
        List<GeoPoint> result = new ArrayList<>(source.size());
        for (NaviLatLng coordinate : source) {
            if (coordinate == null) {
                continue;
            }
            GeoPoint point = new GeoPoint(
                    coordinate.getLatitude(),
                    coordinate.getLongitude());
            if (result.isEmpty() || distanceMeters(result.get(result.size() - 1), point) > 0.05) {
                result.add(point);
            }
        }
        return result;
    }

    private static RouteMatch findClosestRoutePoint(List<GeoPoint> route, GeoPoint current) {
        RouteMatch best = null;
        double bestDistanceSquared = Double.MAX_VALUE;
        for (int i = 0; i + 1 < route.size(); ++i) {
            GeoPoint start = route.get(i);
            GeoPoint end = route.get(i + 1);
            MetricPoint startMetric = toMetric(start, current);
            MetricPoint endMetric = toMetric(end, current);
            double dx = endMetric.x - startMetric.x;
            double dy = endMetric.y - startMetric.y;
            double lengthSquared = dx * dx + dy * dy;
            double fraction = lengthSquared > 0.0
                    ? -(startMetric.x * dx + startMetric.y * dy) / lengthSquared
                    : 0.0;
            fraction = Math.max(0.0, Math.min(1.0, fraction));
            double matchX = startMetric.x + fraction * dx;
            double matchY = startMetric.y + fraction * dy;
            double distanceSquared = matchX * matchX + matchY * matchY;
            if (distanceSquared < bestDistanceSquared) {
                bestDistanceSquared = distanceSquared;
                best = new RouteMatch(i, interpolate(start, end, fraction));
            }
        }
        return best;
    }

    private static List<GeoPoint> sliceRoute(List<GeoPoint> route, RouteMatch match) {
        List<GeoPoint> backward = new ArrayList<>();
        backward.add(match.point);
        GeoPoint cursor = match.point;
        double remaining = BACKWARD_DISTANCE_METERS;
        for (int i = match.segmentIndex; i >= 0 && remaining > 0.0; --i) {
            GeoPoint target = route.get(i);
            double distance = distanceMeters(cursor, target);
            if (distance <= remaining) {
                backward.add(target);
                remaining -= distance;
                cursor = target;
            } else if (distance > 0.0) {
                backward.add(interpolate(cursor, target, remaining / distance));
                remaining = 0.0;
            }
        }
        Collections.reverse(backward);

        List<GeoPoint> result = new ArrayList<>(backward);
        cursor = match.point;
        remaining = FORWARD_DISTANCE_METERS;
        for (int i = match.segmentIndex + 1;
             i < route.size() && remaining > 0.0;
             ++i) {
            GeoPoint target = route.get(i);
            double distance = distanceMeters(cursor, target);
            if (distance <= remaining) {
                result.add(target);
                remaining -= distance;
                cursor = target;
            } else if (distance > 0.0) {
                result.add(interpolate(cursor, target, remaining / distance));
                remaining = 0.0;
            }
        }
        return result;
    }

    private static List<ScreenPoint> simplifyToLimit(List<ScreenPoint> points, int limit) {
        double tolerance = 0.75;
        List<ScreenPoint> simplified = removeDuplicatePoints(points);
        while (simplified.size() > limit && tolerance <= 12.0) {
            simplified = simplify(points, tolerance);
            tolerance *= 1.5;
        }
        if (simplified.size() <= limit) {
            return simplified;
        }
        List<ScreenPoint> sampled = new ArrayList<>(limit);
        for (int i = 0; i < limit; ++i) {
            int index = Math.round(i * (points.size() - 1f) / (limit - 1f));
            sampled.add(points.get(index));
        }
        return removeDuplicatePoints(sampled);
    }

    private static List<ScreenPoint> simplify(List<ScreenPoint> points, double tolerance) {
        if (points.size() <= 2) {
            return removeDuplicatePoints(points);
        }
        boolean[] keep = new boolean[points.size()];
        keep[0] = true;
        keep[points.size() - 1] = true;
        markDouglasPeucker(points, 0, points.size() - 1, tolerance * tolerance, keep);
        List<ScreenPoint> result = new ArrayList<>();
        for (int i = 0; i < points.size(); ++i) {
            if (keep[i]) {
                result.add(points.get(i));
            }
        }
        return removeDuplicatePoints(result);
    }

    private static void markDouglasPeucker(List<ScreenPoint> points,
                                           int start,
                                           int end,
                                           double toleranceSquared,
                                           boolean[] keep) {
        if (end <= start + 1) {
            return;
        }
        ScreenPoint first = points.get(start);
        ScreenPoint last = points.get(end);
        double maximumDistance = -1.0;
        int maximumIndex = -1;
        for (int i = start + 1; i < end; ++i) {
            double distance = distanceToSegmentSquared(points.get(i), first, last);
            if (distance > maximumDistance) {
                maximumDistance = distance;
                maximumIndex = i;
            }
        }
        if (maximumDistance <= toleranceSquared || maximumIndex < 0) {
            return;
        }
        keep[maximumIndex] = true;
        markDouglasPeucker(points, start, maximumIndex, toleranceSquared, keep);
        markDouglasPeucker(points, maximumIndex, end, toleranceSquared, keep);
    }

    private static double distanceToSegmentSquared(ScreenPoint point,
                                                   ScreenPoint start,
                                                   ScreenPoint end) {
        double dx = end.x - start.x;
        double dy = end.y - start.y;
        double lengthSquared = dx * dx + dy * dy;
        double fraction = lengthSquared > 0.0
                ? ((point.x - start.x) * dx + (point.y - start.y) * dy) / lengthSquared
                : 0.0;
        fraction = Math.max(0.0, Math.min(1.0, fraction));
        double deltaX = point.x - (start.x + fraction * dx);
        double deltaY = point.y - (start.y + fraction * dy);
        return deltaX * deltaX + deltaY * deltaY;
    }

    private static List<ScreenPoint> removeDuplicatePoints(List<ScreenPoint> points) {
        List<ScreenPoint> result = new ArrayList<>(points.size());
        for (ScreenPoint point : points) {
            if (result.isEmpty()) {
                result.add(point);
                continue;
            }
            ScreenPoint previous = result.get(result.size() - 1);
            if (previous.x != point.x || previous.y != point.y) {
                result.add(point);
            }
        }
        return result;
    }

    private static GeoPoint interpolate(GeoPoint start, GeoPoint end, double fraction) {
        double value = Math.max(0.0, Math.min(1.0, fraction));
        return new GeoPoint(
                start.latitude + (end.latitude - start.latitude) * value,
                start.longitude + (end.longitude - start.longitude) * value);
    }

    private static MetricPoint toMetric(GeoPoint point, GeoPoint origin) {
        double latitudeRadians = Math.toRadians(origin.latitude);
        double x = Math.toRadians(point.longitude - origin.longitude)
                * EARTH_RADIUS_METERS
                * Math.cos(latitudeRadians);
        double y = Math.toRadians(point.latitude - origin.latitude) * EARTH_RADIUS_METERS;
        return new MetricPoint(x, y);
    }

    private static double distanceMeters(GeoPoint first, GeoPoint second) {
        MetricPoint delta = toMetric(second, first);
        return Math.hypot(delta.x, delta.y);
    }

    /** North-up projection shared by the route and current-position marker. */
    private static final class Projection {
        private final GeoPoint origin;
        private final double centerX;
        private final double centerY;
        private final double scale;

        private Projection(GeoPoint origin, double centerX, double centerY, double scale) {
            this.origin = origin;
            this.centerX = centerX;
            this.centerY = centerY;
            this.scale = scale;
        }

        static Projection create(List<GeoPoint> points, GeoPoint origin) {
            double minX = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE;
            double minY = Double.MAX_VALUE;
            double maxY = -Double.MAX_VALUE;
            for (GeoPoint point : points) {
                MetricPoint metric = toMetric(point, origin);
                minX = Math.min(minX, metric.x);
                maxX = Math.max(maxX, metric.x);
                minY = Math.min(minY, metric.y);
                maxY = Math.max(maxY, metric.y);
            }
            double rangeX = Math.max(MIN_RANGE_METERS, maxX - minX);
            double rangeY = Math.max(MIN_RANGE_METERS, maxY - minY);
            double availableWidth = MAP_WIDTH - MAP_PADDING_LEFT - MAP_PADDING_RIGHT;
            double availableHeight = MAP_HEIGHT - MAP_PADDING_TOP - MAP_PADDING_BOTTOM;
            double scale = Math.min(availableWidth / rangeX, availableHeight / rangeY);
            return new Projection(
                    origin,
                    (minX + maxX) * 0.5,
                    (minY + maxY) * 0.5,
                    scale);
        }

        List<ScreenPoint> project(List<GeoPoint> points) {
            List<ScreenPoint> result = new ArrayList<>(points.size());
            for (GeoPoint point : points) {
                result.add(project(point));
            }
            return result;
        }

        ScreenPoint project(GeoPoint point) {
            ScreenPoint projected = projectUnclamped(point);
            return new ScreenPoint(
                    Math.max(0, Math.min(MAP_WIDTH - 1, projected.x)),
                    Math.max(0, Math.min(MAP_HEIGHT - 1, projected.y)));
        }

        ScreenPoint projectUnclamped(GeoPoint point) {
            MetricPoint metric = toMetric(point, origin);
            double centerScreenX = MAP_PADDING_LEFT
                    + (MAP_WIDTH - MAP_PADDING_LEFT - MAP_PADDING_RIGHT) * 0.5;
            double centerScreenY = MAP_PADDING_TOP
                    + (MAP_HEIGHT - MAP_PADDING_TOP - MAP_PADDING_BOTTOM) * 0.5;
            int x = (int)Math.round(centerScreenX + (metric.x - centerX) * scale);
            int y = (int)Math.round(centerScreenY - (metric.y - centerY) * scale);
            return new ScreenPoint(x, y);
        }
    }
}
