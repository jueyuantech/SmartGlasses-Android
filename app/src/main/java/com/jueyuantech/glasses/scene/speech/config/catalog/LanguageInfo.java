package com.jueyuantech.glasses.scene.speech.config.catalog;

import androidx.annotation.NonNull;

public final class LanguageInfo {
    private String id;
    private String title;
    private String listeningText;
    private int textDirection;

    @NonNull
    public String getId() { return id; }

    @NonNull
    public String getTitle() { return title; }

    @NonNull
    public String getListeningText() { return listeningText; }

    public int getTextDirection() { return textDirection; }
}


