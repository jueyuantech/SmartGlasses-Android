package com.jueyuantech.glasses.util;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.R;

import java.util.Locale;

/**
 * 将底层 BLE/GATT/OTA 的英文异常信息映射为面向用户的中文提示，
 * 避免英文错误串直接透传到 Toast / 弹窗。
 * 原始错误信息仍保留在 CaseOtaStore 的日志（logsText）中，便于排查。
 */
public final class OtaErrorLocalizer {

    private OtaErrorLocalizer() {
    }

    @NonNull
    public static String localize(@NonNull Context context, @Nullable String message) {
        if (TextUtils.isEmpty(message)) {
            return context.getString(R.string.ota_err_unknown);
        }
        String lower = message.toLowerCase(Locale.US);
        if (lower.contains("connection state error")
                || lower.contains("connectgatt")
                || (lower.contains("connect") && lower.contains("timeout"))
                || lower.contains("disconnected")) {
            return context.getString(R.string.ota_err_connect_failed);
        }
        if (lower.contains("status box")) {
            return context.getString(R.string.ota_err_query_box_failed);
        }
        if (lower.contains("write timeout")
                || lower.contains("write timed out")
                || lower.contains("write failed")) {
            return context.getString(R.string.ota_err_gatt_write_failed);
        }
        if (lower.contains("discover")
                || lower.contains("service not found")
                || lower.contains("characteristic")
                || lower.contains("cccd")) {
            return context.getString(R.string.ota_err_service_discovery_failed);
        }
        if (lower.contains("bluetooth adapter")) {
            return context.getString(R.string.ota_err_bt_unavailable);
        }
        if (lower.contains("interrupted")) {
            return context.getString(R.string.ota_err_interrupted);
        }
        if (lower.contains("address")) {
            return context.getString(R.string.ota_err_invalid_address);
        }
        if (lower.contains("timeout")) {
            return context.getString(R.string.ota_err_timeout);
        }
        // 包含中文的提示原样返回
        for (int i = 0; i < message.length(); i++) {
            if (Character.UnicodeScript.of(message.charAt(i)) == Character.UnicodeScript.HAN) {
                return message;
            }
        }
        // 无法识别的英文异常：不再透传原始英文，统一给出通用提示，细节保留在日志中
        return context.getString(R.string.ota_err_unknown);
    }
}
