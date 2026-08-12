package com.jueyuantech.glasses.util;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresPermission;

public final class BroadcastUtil {

    private BroadcastUtil() {
    }

    public static void registerNotExported(@NonNull Context context,
                                           @NonNull BroadcastReceiver receiver,
                                           @NonNull IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
    }

    public static void registerExported(@NonNull Context context,
                                        @NonNull BroadcastReceiver receiver,
                                        @NonNull IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
    }

    @RequiresPermission(value = "android.permission.BROADCAST_STICKY", conditional = true)
    @Nullable
    public static Intent registerNotExportedSticky(@NonNull Context context,
                                                   @Nullable BroadcastReceiver receiver,
                                                   @NonNull IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            return context.registerReceiver(receiver, filter);
        }
    }
}
