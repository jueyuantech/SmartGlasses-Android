package com.jueyuantech.glasses.stt.engin.azure;

import android.content.Context;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;

public class AzureSwedenCentralStt extends AzureStt {

    public AzureSwedenCentralStt(Context context, @NonNull ProcessorRuntimeConfig config) {
        super(context, config);
    }

    @Override
    public String getName() {
        return "";
    }

    @Override
    public String getServiceId() {
        return "";
    }

    @Override
    public String getLocalParam() {
        return "";
    }
}
