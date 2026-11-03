package com.jueyuantech.glasses.scene.speech.config.catalog;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

public final class LanguageInfo {
    private String id;
    private String title;
    @SerializedName("displayNameKey")
    private String displayNameKey;
    private String listeningText;
    private int textDirection;

    @NonNull
    public String getId() { return id; }

    @NonNull
    public String getTitle() { return title; }

    @Nullable
    public String getDisplayNameKey() { return displayNameKey; }

    @NonNull
    public String getListeningText() { return listeningText; }

    public int getTextDirection() { return textDirection; }

    private static final int RES_ID_NOT_FOUND = 0;

    @Nullable
    public String getDisplayName(@NonNull Context context) {
        if (TextUtils.isEmpty(displayNameKey)) {
            return null;
        }
        int resId = context.getResources().getIdentifier(displayNameKey, "string", context.getPackageName());
        if (resId == RES_ID_NOT_FOUND) {
            return null;
        }
        String name = context.getString(resId);
        if (TextUtils.isEmpty(name)) {
            return null;
        }
        if (title != null && title.equals(name)) {
            return null;
        }
        return name;
    }
}
