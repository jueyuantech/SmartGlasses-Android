package com.jueyuantech.glasses;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Base64;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.AppUtil;
import com.jueyuantech.glasses.util.BitmapUtil;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.NotificationTextUtil;
import com.jueyuantech.venussdk.VNUtils;
import com.jueyuantech.venussdk.bean.TimeConfig;
import com.jueyuantech.venussdk.bean.VNNotificationInfo;

import java.text.SimpleDateFormat;

public class NotificationPushListenerService extends NotificationListenerService {

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        // TODO Auto-generated method stub
        String packageName = sbn.getPackageName();

        if (!NotificationPushManager.getInstance().isPushEnable()) {
            return;
        }

        if (!NotificationPushManager.getInstance().isPkgAllowed(packageName)) {
            return;
        }

        Bundle extras = sbn.getNotification().extras;
        int id = sbn.getId();
        // 微信单聊等 MessagingStyle 通知可能不带 EXTRA_TITLE / EXTRA_TEXT（发送人与正文在 EXTRA_MESSAGES 里），
        // 直接读这两个字段会得到空标题空正文，眼镜端就表现为收不到单聊消息。统一走解析器兜底。
        NotificationTextUtil.Content content = NotificationTextUtil.resolve(extras);
        String title = content.getTitle();
        String text = content.getText();
        long postTime = sbn.getPostTime();
        LogUtil.i("Notification - id: " + id + ", packageName: " + packageName + ", title: " + title + ", text: " + text + ", postTime: " + postTime);
        LogUtil.i("Notification raw extras - title: " + rawString(extras, Notification.EXTRA_TITLE)
                + ", text: " + rawString(extras, Notification.EXTRA_TEXT)
                + ", bigText: " + rawString(extras, Notification.EXTRA_BIG_TEXT)
                + ", conversationTitle: " + rawString(extras, Notification.EXTRA_CONVERSATION_TITLE)
                + ", hasMessages: " + (null != extras && null != extras.get(Notification.EXTRA_MESSAGES)));

        String sbnStr = sbn.toString();
        LogUtil.i("Notification sbnStr " + sbnStr);
        String notifyStr = sbn.getNotification().toString();
        LogUtil.i("Notification notifyStr " + notifyStr);

        VNNotificationInfo notificationInfo = new VNNotificationInfo();
        notificationInfo.setId(sbn.getId());
        notificationInfo.setTitle(title);
        notificationInfo.setMsg(text);
        notificationInfo.setPostTime(sbn.getPostTime() / 1000);

        SimpleDateFormat venusSysSdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        TimeConfig timeConfig = new TimeConfig();
        timeConfig.setTime(venusSysSdf.format(new java.util.Date()));
        timeConfig.setTimestamp(System.currentTimeMillis());
        notificationInfo.setTimeConfig(timeConfig);

        notificationInfo.setType(0);
        notificationInfo.setDuration(3);

        //Bitmap bitmap = getBitmapFromVectorDrawable(this, R.drawable.outline_doorbell_24);
        Bitmap appIconBmp = AppUtil.getAppIcon(getApplicationContext(), packageName);
        String bmpStr = null;
        try {
            int model = DeviceManager.getInstance().getBoundDeviceModel();
            if (Constants.DEVICE_MODEL_H6 == model) {
                notificationInfo.setIconBytes(VNUtils.encodeBmpBytesOTSU(appIconBmp, 32, 32, false));
            } else {
                notificationInfo.setIconBitmap(VNUtils.encodeBmpBase64OTSU(appIconBmp, 32, 32, false));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        DeviceManager.getInstance().requestAddNotification(notificationInfo, null);
    }

    // 在删除消息时触发
    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        // TODO Auto-generated method stub
        Bundle extras = sbn.getNotification().extras;
        String packageName = sbn.getPackageName();
        LogUtil.i("Notification packageName " + packageName);
        if (!NotificationPushManager.getInstance().isPkgAllowed(packageName)) {
            return;
        }

        VNNotificationInfo notificationInfo = new VNNotificationInfo();
        notificationInfo.setId(sbn.getId());
        DeviceManager.getInstance().requestRemoveNotification(notificationInfo, null);
    }

    /**
     * 监听断开
     */
    @Override
    public void onListenerDisconnected() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            // 通知侦听器断开连接 - 请求重新绑定
            requestRebind(new ComponentName(this, NotificationListenerService.class));
        }
    }

    private static String rawString(Bundle extras, String key) {
        if (extras == null) {
            return null;
        }
        try {
            return extras.getString(key);
        } catch (RuntimeException error) {
            return "error:" + error.getClass().getSimpleName();
        }
    }

    private byte[] getVenusBmpBytes(Bitmap bitmap) {        if (null == bitmap) {
            return new byte[0];
        }

        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        byte[] venusChannel = new byte[width * height];
        int index = 0;
        for (int h = 0; h < height; h++) {
            for (int w = 0; w < width; w++) {
                int clr = bitmap.getPixel(w, h);
                //LogUtil.i("r-" + Color.red(clr) + " g-" + Color.green(clr) + " b-" + Color.blue(clr) + " a-" + Color.alpha(clr));
                venusChannel[index++] = (byte) Color.green(clr);
            }
        }
        return venusChannel;
    }

    private static Bitmap getBitmapFromVectorDrawable(Context context, int drawableId) {
        Drawable drawable = ContextCompat.getDrawable(context, drawableId);
        if (drawable == null) {
            return null;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            drawable = (DrawableCompat.wrap(drawable)).mutate();
        }

        Bitmap bitmap = Bitmap.createBitmap(drawable.getIntrinsicWidth(),
                drawable.getIntrinsicHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        drawable.draw(canvas);

        return bitmap;
    }
}
