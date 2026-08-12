package com.jytekai.floatair.device.core.runtime;

import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

public class FAH6AppRegistry {
    private final Map<Integer, RegisteredApp> registeredApps = new LinkedHashMap<>();

    public FAH6AppRegistry() {}

    public synchronized void registerAll(Collection<FloatairApp> appSpecs) {
        clear();
        if (appSpecs == null) {
            return;
        }
        for (FloatairApp appSpec : appSpecs) {
            register(appSpec, null);
        }
    }

    public synchronized RegisteredApp register(FloatairApp appSpec, FloatairAppCallback callback) {
        if (appSpec == null) {
            return null;
        }
        RegisteredApp current = registeredApps.get(appSpec.getId());
        if (current != null) {
            if (callback == null) {
                return current;
            }
            FloatairAppCallback currentCallback = current.getCallback();
            if (currentCallback != null && currentCallback != callback) {
                return null;
            }
            if (currentCallback == callback) {
                return current;
            }
        }
        RegisteredApp registeredApp = new RegisteredApp(appSpec, callback);
        registeredApps.put(appSpec.getId(), registeredApp);
        return registeredApp;
    }

    public synchronized RegisteredApp get(int appId) {
        return registeredApps.get(appId);
    }

    public synchronized void unregister(int appId) {
        registeredApps.remove(appId);
    }

    public synchronized boolean unregister(int appId, RegisteredApp expected) {
        RegisteredApp current = registeredApps.get(appId);
        if (current == null) {
            return false;
        }
        if (expected != null && current != expected) {
            return false;
        }
        registeredApps.remove(appId);
        return true;
    }

    public synchronized boolean isActive(int appId, RegisteredApp expected) {
        RegisteredApp current = registeredApps.get(appId);
        if (current == null) {
            return false;
        }
        return expected == null || current == expected;
    }

    public synchronized Integer findAppIdByName(String appName) {
        if (appName == null || appName.length() == 0) {
            return null;
        }
        for (RegisteredApp registeredApp : registeredApps.values()) {
            if (registeredApp == null || registeredApp.getAppSpec() == null) {
                continue;
            }
            String name = registeredApp.getAppSpec().getName();
            if (appName.equals(name)) {
                return registeredApp.getAppSpec().getId();
            }
        }
        return null;
    }

    public synchronized void clear() {
        registeredApps.clear();
    }

    public static final class RegisteredApp {
        private final FloatairApp appSpec;
        private final FloatairAppCallback callback;

        public RegisteredApp(FloatairApp appSpec, FloatairAppCallback callback) {
            this.appSpec = appSpec;
            this.callback = callback;
        }

        public FloatairApp getAppSpec() {
            return appSpec;
        }

        public FloatairAppCallback getCallback() {
            return callback;
        }

        public void dispatchPayload(FABizPayload payload) {
            if (callback != null) {
                callback.onPayload(appSpec, payload);
            }
        }

        public void dispatchMessage(String message) {
            if (callback != null) {
                callback.onMessage(appSpec, message);
            }
        }
    }
}
