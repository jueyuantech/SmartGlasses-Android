package com.jytekai.floatair.device.api;

import com.jytekai.floatair.device.core.FASystemRawClient;
import com.jytekai.floatair.device.core.runtime.FAH6RuntimeListener;
import com.jytekai.floatair.device.core.runtime.FAH6Runtime;
import com.jytekai.floatair.device.core.runtime.FARuntimeState;
import com.jytekai.floatair.device.ext.FAExtRawClient;

import java.util.Collection;

public interface FADeviceApiV3 {
    void start(Collection<FloatairApp> apps);

    FloatairAppHandle registerApp(FloatairApp app, FloatairAppCallback callback);

    void stop();

    FAH6Runtime runtime();

    FARuntimeState getRuntimeState();

    boolean isBizReady();

    void onLinkConnected();

    void beginBizHandshake();

    void addRuntimeListener(FAH6RuntimeListener listener);

    void removeRuntimeListener(FAH6RuntimeListener listener);

    FASystemRawClient system();

    FAExtRawClient ext();
}
