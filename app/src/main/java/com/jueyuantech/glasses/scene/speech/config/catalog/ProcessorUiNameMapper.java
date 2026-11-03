package com.jueyuantech.glasses.scene.speech.config.catalog;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Map;

public final class ProcessorUiNameMapper {
    private static final Map<String, String> NAME_MAP = new HashMap<>();

    static {
        NAME_MAP.put("azure.audio.transcribe", "Azure · 转写");
        NAME_MAP.put("azure.audio.translate", "Azure · 翻译");
        NAME_MAP.put("azure-westus.audio.transcribe", "Azure · 美西 · 转写");
        NAME_MAP.put("azure-westus.audio.translate", "Azure · 美西 · 翻译");
        NAME_MAP.put("azure-swc.audio.transcribe", "Azure · 瑞典中部 · 转写");
        NAME_MAP.put("azure-swc.audio.translate", "Azure · 瑞典中部 · 翻译");
        NAME_MAP.put("iflytek.audio.transcribe", "讯飞 · 本地 · 转写");
        NAME_MAP.put("iflytek-webasr.audio.transcribe", "讯飞 · WebAsr · 转写");
        NAME_MAP.put("iflytek-webniu.audio.transcribe", "讯飞 · WebNiu · 转写");
        NAME_MAP.put("iflytek-webiat.audio.transcribe", "讯飞 · WebIatMul · 自动识别");
        NAME_MAP.put("niu.text.translate", "Niu · 文本翻译");
        NAME_MAP.put("aispeech.audio.transcribe", "思必驰 · 转写");
        NAME_MAP.put("mock.audio.transcribe", "Mock · 转写");
        NAME_MAP.put("mock.audio.translate", "Mock · 翻译");
    }

    private ProcessorUiNameMapper() {
    }

    @Nullable
    public static String getUiName(@NonNull String processorId) {
        return NAME_MAP.get(processorId);
    }
}
