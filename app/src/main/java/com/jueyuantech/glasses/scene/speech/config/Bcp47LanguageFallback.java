package com.jueyuantech.glasses.scene.speech.config;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.scene.speech.config.catalog.LanguageCatalog;
import com.jueyuantech.glasses.scene.speech.config.catalog.LanguageInfo;
import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorCapability;
import com.jueyuantech.glasses.scene.speech.config.catalog.VendorLanguageOption;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Bcp47LanguageFallback {

    private Bcp47LanguageFallback() {
    }

    @Nullable
    public static String resolveSourceLanguageId(@NonNull ProcessorCapability capability,
                                                 @Nullable String requestedLangId) {
        if (TextUtils.isEmpty(requestedLangId)) {
            return null;
        }
        if (capability.findSource(requestedLangId) != null) {
            return requestedLangId;
        }
        String base = extractBaseLanguage(requestedLangId);
        String region = extractRegion(requestedLangId);
        for (VendorLanguageOption option : capability.getSourceLanguages()) {
            String candidate = option.getLangId();
            String candidateBase = extractBaseLanguage(candidate);
            if (!base.equals(candidateBase)) {
                continue;
            }
            if (!TextUtils.isEmpty(region)) {
                String candidateRegion = extractRegion(candidate);
                if (region.equals(candidateRegion)) {
                    return candidate;
                }
            }
            return candidate;
        }
        return null;
    }

    @Nullable
    public static String resolveTargetLanguageId(@NonNull VendorLanguageOption sourceOption,
                                                 @Nullable String requestedTargetLangId) {
        if (TextUtils.isEmpty(requestedTargetLangId)) {
            return null;
        }
        if (sourceOption.findTarget(requestedTargetLangId) != null) {
            return requestedTargetLangId;
        }
        String base = extractBaseLanguage(requestedTargetLangId);
        String region = extractRegion(requestedTargetLangId);
        for (VendorLanguageOption target : sourceOption.getTargets()) {
            String candidate = target.getLangId();
            String candidateBase = extractBaseLanguage(candidate);
            if (!base.equals(candidateBase)) {
                continue;
            }
            if (!TextUtils.isEmpty(region)) {
                String candidateRegion = extractRegion(candidate);
                if (region.equals(candidateRegion)) {
                    return candidate;
                }
            }
            return candidate;
        }
        return null;
    }

    @Nullable
    public static LanguageInfo findLanguageInfo(@NonNull LanguageCatalog catalog,
                                                @Nullable String languageId) {
        if (TextUtils.isEmpty(languageId)) {
            return null;
        }
        LanguageInfo direct = catalog.find(languageId);
        if (direct != null) {
            return direct;
        }
        String base = extractBaseLanguage(languageId);
        String region = extractRegion(languageId);
        LanguageInfo baseMatch = null;
        for (Map.Entry<String, LanguageInfo> entry : catalog.getLanguages().entrySet()) {
            String candidate = entry.getKey();
            String candidateBase = extractBaseLanguage(candidate);
            if (!base.equals(candidateBase)) {
                continue;
            }
            if (!TextUtils.isEmpty(region)) {
                String candidateRegion = extractRegion(candidate);
                if (region.equals(candidateRegion)) {
                    return entry.getValue();
                }
            }
            if (baseMatch == null) {
                baseMatch = entry.getValue();
            }
        }
        return baseMatch;
    }

    @NonNull
    public static String resolveFallbackListeningHint(@NonNull LanguageCatalog catalog,
                                                      @Nullable String preferredSourceLangId) {
        List<String> candidateIds = new ArrayList<>();
        if (!TextUtils.isEmpty(preferredSourceLangId)) {
            candidateIds.add(preferredSourceLangId);
        }
        Locale locale = Locale.getDefault();
        if (locale != null) {
            String tag = locale.toLanguageTag();
            if (!TextUtils.isEmpty(tag)) {
                candidateIds.add(tag);
            }
            String lang = locale.getLanguage();
            if (!TextUtils.isEmpty(lang)) {
                candidateIds.add(lang);
                if (locale.getCountry() != null && !locale.getCountry().isEmpty()) {
                    candidateIds.add(lang + "-" + locale.getCountry());
                }
            }
            if (Locale.SIMPLIFIED_CHINESE.getLanguage().equals(lang)) {
                candidateIds.add("zh-Hans");
            } else if (Locale.TRADITIONAL_CHINESE.getLanguage().equals(lang)) {
                candidateIds.add("zh-Hant");
            }
        }
        candidateIds.add("zh-Hans");
        candidateIds.add("en");
        for (String candidateId : candidateIds) {
            LanguageInfo info = findLanguageInfo(catalog, candidateId);
            if (info == null) {
                continue;
            }
            String text = info.getListeningText();
            if (!TextUtils.isEmpty(text)) {
                return text;
            }
        }
        return "Listening...";
    }

    @NonNull
    private static String extractBaseLanguage(@NonNull String languageId) {
        int dash = languageId.indexOf('-');
        if (dash <= 0) {
            return languageId;
        }
        return languageId.substring(0, dash);
    }

    @Nullable
    private static String extractRegion(@NonNull String languageId) {
        int first = languageId.indexOf('-');
        if (first < 0 || first == languageId.length() - 1) {
            return null;
        }
        String rest = languageId.substring(first + 1);
        int second = rest.indexOf('-');
        if (second < 0) {
            return rest;
        }
        if (second == 0) {
            return null;
        }
        return rest.substring(0, second);
    }
}
