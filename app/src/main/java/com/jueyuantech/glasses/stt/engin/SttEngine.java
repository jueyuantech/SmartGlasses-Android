package com.jueyuantech.glasses.stt.engin;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;
import com.jueyuantech.glasses.scene.speech.config.catalog.CapabilityRegistry;
import com.jueyuantech.glasses.scene.speech.config.catalog.LanguageInfo;

import okhttp3.Response;
import okhttp3.WebSocket;

public abstract class SttEngine {

    public static final int STT_MSG_TYPE_VAR = 0;
    public static final int STT_MSG_TYPE_REC = 1;

    private String mSourceLanguageHint = "";
    private String mTargetLanguageHint = "";

    public String getSourceLanguageHint() {
        return mSourceLanguageHint;
    }

    public void setSourceLanguageHint(String sourceLanguageHint) {
        this.mSourceLanguageHint = sourceLanguageHint;
    }

    public String getTargetLanguageHint() {
        return mTargetLanguageHint;
    }

    public void setTargetLanguageHint(String targetLanguageHint) {
        this.mTargetLanguageHint = targetLanguageHint;
    }

    protected void applyLanguageHintsFromConfig(@NonNull Context context, @NonNull ProcessorRuntimeConfig config) {
        CapabilityRegistry registry = CapabilityRegistry.getInstance(context.getApplicationContext());
        String srcLangId = config.getSourceLanguageId();
        if (!TextUtils.isEmpty(srcLangId)) {
            LanguageInfo srcInfo = registry.getLanguageCatalog().find(srcLangId);
            if (srcInfo != null && !TextUtils.isEmpty(srcInfo.getTitle())) {
                setSourceLanguageHint(srcInfo.getTitle());
            }
        }
        String tgtLangId = config.getTargetLanguageId();
        if (!TextUtils.isEmpty(tgtLangId)) {
            LanguageInfo tgtInfo = registry.getLanguageCatalog().find(tgtLangId);
            if (tgtInfo != null && !TextUtils.isEmpty(tgtInfo.getTitle())) {
                setTargetLanguageHint(tgtInfo.getTitle());
            }
        }
    }

    public abstract String getName();

    public abstract String getServiceId();

    public abstract String getLocalParam();

    public abstract void initParam(String params);

    public abstract void connect();

    public abstract void disconnect();

    public abstract boolean shouldRetry(int errCode);

    public abstract void send(byte[] data);

    public interface OnSocketListener {
        void onOpen(WebSocket webSocket, Response response);

        void onMessage(WebSocket webSocket, String msg);

        void onClosing(WebSocket webSocket, int code, String reason);

        void onFailure(WebSocket webSocket, Throwable t, Response response);
    }


    protected OnSttListener mOnSttListener;

    public void setOnSttListener(OnSttListener listener) {
        this.mOnSttListener = listener;
    }

    public interface OnSttListener {
        void onConnect(String sid);

        void onError(int code, String msg);

        /**
         * @param speakerId
         * @param type          {@link #STT_MSG_TYPE_VAR}, {@link #STT_MSG_TYPE_REC}
         * @param transcribeStr
         * @param translateStr
         */
        void onMessage(long segmentId, String speakerId, int type, String transcribeStr, String translateStr);
    }
}
