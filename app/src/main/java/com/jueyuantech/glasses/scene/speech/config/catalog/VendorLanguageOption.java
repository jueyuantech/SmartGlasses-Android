package com.jueyuantech.glasses.scene.speech.config.catalog;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

public final class VendorLanguageOption {
    private String langId;
    private String vendorTag;
    private String reverseSourceLangId;
    private List<VendorLanguageOption> targets;

    @NonNull
    public String getLangId() { return langId; }

    @NonNull
    public String getVendorTag() { return vendorTag; }

    @Nullable
    public String getReverseSourceLangId() { return reverseSourceLangId; }

    @NonNull
    public List<VendorLanguageOption> getTargets() {
        return targets == null ? Collections.<VendorLanguageOption>emptyList() : Collections.unmodifiableList(targets);
    }

    @Nullable
    public VendorLanguageOption findTarget(@NonNull String targetLangId) {
        for (VendorLanguageOption target : getTargets()) {
            if (targetLangId.equals(target.getLangId())) {
                return target;
            }
        }
        return null;
    }
}


