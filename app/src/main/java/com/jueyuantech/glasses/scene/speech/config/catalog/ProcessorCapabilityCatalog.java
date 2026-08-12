package com.jueyuantech.glasses.scene.speech.config.catalog;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ProcessorCapabilityCatalog {
    private final int version;
    private final Map<String, ProcessorCapability> processors;

    public ProcessorCapabilityCatalog(int version, @NonNull List<ProcessorCapability> entries) {
        this.version = version;
        Map<String, ProcessorCapability> map = new LinkedHashMap<>();
        for (ProcessorCapability entry : entries) {
            map.put(entry.getId(), entry);
        }
        this.processors = Collections.unmodifiableMap(map);
    }

    public int getVersion() { return version; }

    @Nullable
    public ProcessorCapability find(@NonNull String processorId) { return processors.get(processorId); }

    @NonNull
    public Map<String, ProcessorCapability> getProcessors() { return processors; }
}


