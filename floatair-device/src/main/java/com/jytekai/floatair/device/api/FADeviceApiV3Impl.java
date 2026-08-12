package com.jytekai.floatair.device.api;

import com.jytekai.floatair.device.core.FASystemRawClient;
import com.jytekai.floatair.device.core.runtime.FAH6Runtime;
import com.jytekai.floatair.device.core.runtime.FAH6RuntimeListener;
import com.jytekai.floatair.device.core.runtime.FARuntimeState;
import com.jytekai.floatair.device.ext.FAExtRawClient;

import java.util.Collection;

public class FADeviceApiV3Impl implements FADeviceApiV3 {
    private final FAH6Runtime runtime;
    private final FASystemRawClient systemRawClient;
    private final FAExtRawClient extRawClient;

    public FADeviceApiV3Impl() {
        this.runtime = new FAH6Runtime();
        this.systemRawClient = new FASystemRawClient(runtime);
        this.extRawClient = new FAExtRawClient(runtime);
    }

    @Override
    public void start(Collection<FloatairApp> apps) {
        runtime.start(apps);
    }

    @Override
    public FloatairAppHandle registerApp(FloatairApp app, FloatairAppCallback callback) {
        return extRawClient.registerApp(app, callback);
    }

    @Override
    public void stop() {
        runtime.stop();
    }

    @Override
    public FAH6Runtime runtime() {
        return runtime;
    }

    @Override
    public FARuntimeState getRuntimeState() {
        return runtime.getRuntimeState();
    }

    @Override
    public boolean isBizReady() {
        return runtime.getRuntimeState().isBizReady();
    }

    @Override
    public void onLinkConnected() {
        runtime.onLinkConnected();
    }

    @Override
    public void beginBizHandshake() {
        runtime.beginBizHandshake();
    }

    @Override
    public void addRuntimeListener(FAH6RuntimeListener listener) {
        runtime.addListener(listener);
    }

    @Override
    public void removeRuntimeListener(FAH6RuntimeListener listener) {
        runtime.removeListener(listener);
    }

    @Override
    public FASystemRawClient system() {
        return systemRawClient;
    }

    @Override
    public FAExtRawClient ext() {
        return extRawClient;
    }
}
