package com.jueyuantech.glasses.amap;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;

/** Collects cruising speed from Android location independently of the navigation SDK. */
public final class PhoneSpeedTracker implements LocationListener {
    public interface Listener {
        void onSpeedChanged(float speedKmh);
    }

    private static final long LOCATION_INTERVAL_MS = 1000L;
    private static final float MAX_LOCATION_ACCURACY_METERS = 50f;
    private static final float MIN_MOVING_SPEED_KMH = 1f;
    private static final float MAX_REASONABLE_SPEED_KMH = 300f;

    private final Context context;
    private final LocationManager locationManager;
    private final Listener listener;
    private Location lastLocation;
    private boolean tracking;

    public PhoneSpeedTracker(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        locationManager = (LocationManager) this.context.getSystemService(
                Context.LOCATION_SERVICE);
        this.listener = listener;
    }

    public void start() {
        if (tracking || locationManager == null || !hasLocationPermission()) {
            return;
        }
        boolean registered = requestProvider(LocationManager.GPS_PROVIDER);
        registered |= requestProvider(LocationManager.NETWORK_PROVIDER);
        tracking = registered;
    }

    public void stop() {
        if (tracking && locationManager != null) {
            try {
                locationManager.removeUpdates(this);
            } catch (SecurityException ignored) {
            }
        }
        tracking = false;
        lastLocation = null;
    }

    @Override
    public void onLocationChanged(Location location) {
        if (location == null
                || (location.hasAccuracy()
                && location.getAccuracy() > MAX_LOCATION_ACCURACY_METERS)) {
            return;
        }
        float speedKmh = speedKmh(location);
        lastLocation = new Location(location);
        if (speedKmh > MAX_REASONABLE_SPEED_KMH) {
            return;
        }
        listener.onSpeedChanged(speedKmh < MIN_MOVING_SPEED_KMH ? 0f : speedKmh);
    }

    @Override
    public void onProviderEnabled(String provider) {
        // Registered providers resume automatically.
    }

    @Override
    public void onProviderDisabled(String provider) {
        // Keep the other provider active and wait for this provider to return.
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
        // Retained for devices below Android Q.
    }

    private boolean requestProvider(String provider) {
        try {
            locationManager.requestLocationUpdates(
                    provider,
                    LOCATION_INTERVAL_MS,
                    0f,
                    this,
                    Looper.getMainLooper());
            return true;
        } catch (IllegalArgumentException | SecurityException ignored) {
            return false;
        }
    }

    private boolean hasLocationPermission() {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private float speedKmh(Location location) {
        if (location.hasSpeed()) {
            return Math.max(0f, location.getSpeed() * 3.6f);
        }
        String provider = location.getProvider();
        if (lastLocation == null
                || provider == null
                || !provider.equals(lastLocation.getProvider())) {
            return 0f;
        }
        long elapsedMs = location.getTime() - lastLocation.getTime();
        if (elapsedMs <= 0L || elapsedMs > 10_000L) {
            return 0f;
        }
        return Math.max(0f, lastLocation.distanceTo(location) * 3600f / elapsedMs);
    }
}
