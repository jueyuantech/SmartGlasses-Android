package com.jueyuantech.glasses.util;

import android.app.Notification;
import android.app.Person;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

/**
 * 通知标题与正文提取。
 */
public final class NotificationTextUtil {

    /** MessagingStyle 单条消息 Bundle 的键，见 NotificationCompat.MessagingStyle.Message#toBundle。 */
    private static final String KEY_MESSAGE_TEXT = "text";
    private static final String KEY_MESSAGE_TIME = "time";
    private static final String KEY_MESSAGE_SENDER = "sender";

    private NotificationTextUtil() {
    }

    /** 解析结果：标题与正文，取不到时为 null。 */
    public static final class Content {
        @Nullable
        private final String title;
        @Nullable
        private final String text;

        Content(@Nullable String title, @Nullable String text) {
            this.title = title;
            this.text = text;
        }

        @Nullable
        public String getTitle() {
            return title;
        }

        @Nullable
        public String getText() {
            return text;
        }
    }

    public static Content resolve(@Nullable Bundle extras) {
        Message lastMessage = lastMessage(extras);
        String title = firstNonEmpty(
                readText(extras, Notification.EXTRA_TITLE),
                readText(extras, Notification.EXTRA_CONVERSATION_TITLE),
                lastMessage == null ? null : lastMessage.sender);
        String text = firstNonEmpty(
                readText(extras, Notification.EXTRA_TEXT),
                readText(extras, Notification.EXTRA_BIG_TEXT),
                lastMessage == null ? null : lastMessage.text,
                readText(extras, Notification.EXTRA_SUB_TEXT),
                lastTextLine(extras));
        return new Content(title, text);
    }

    /** 读取任意文本型字段，统一走 getCharSequence 以兼容 SpannableString 等非 String 实现。 */
    @Nullable
    public static String readText(@Nullable Bundle bundle, String key) {
        if (bundle == null) {
            return null;
        }
        try {
            CharSequence value = bundle.getCharSequence(key);
            if (value == null) {
                return null;
            }
            String text = value.toString().trim();
            return text.isEmpty() ? null : text;
        } catch (RuntimeException error) {
            return null;
        }
    }

    @Nullable
    private static String lastTextLine(@Nullable Bundle extras) {
        if (extras == null) {
            return null;
        }
        try {
            CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines == null || lines.length == 0) {
                return null;
            }
            for (int i = lines.length - 1; i >= 0; i--) {
                if (lines[i] == null) {
                    continue;
                }
                String line = lines[i].toString().trim();
                if (!line.isEmpty()) {
                    return line;
                }
            }
            return null;
        } catch (RuntimeException error) {
            return null;
        }
    }

    /** 取 MessagingStyle 中最后一条有正文的消息（按时间取最大，取不到时间时取数组末尾）。 */
    @Nullable
    private static Message lastMessage(@Nullable Bundle extras) {
        Parcelable[] rawMessages = rawMessages(extras);
        if (rawMessages == null) {
            return null;
        }
        Message candidate = null;
        for (Parcelable parcelable : rawMessages) {
            if (!(parcelable instanceof Bundle)) {
                continue;
            }
            Bundle bundle = (Bundle) parcelable;
            String text = readText(bundle, KEY_MESSAGE_TEXT);
            if (text == null) {
                continue;
            }
            long time = 0L;
            try {
                time = bundle.getLong(KEY_MESSAGE_TIME, 0L);
            } catch (RuntimeException ignored) {
                // 消息体没有时间字段时按顺序兜底
            }
            if (candidate == null || time >= candidate.time) {
                candidate = new Message(readSender(bundle), text, time);
            }
        }
        return candidate;
    }

    @Nullable
    @SuppressWarnings("deprecation")
    private static Parcelable[] rawMessages(@Nullable Bundle extras) {
        if (extras == null) {
            return null;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle.class);
            }
            return extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        } catch (RuntimeException error) {
            LogUtil.w("notification messages parse failed: " + error);
            return null;
        }
    }

    /** 发送人可能是 CharSequence（旧版）或 Person（API 28+）。 */
    @Nullable
    private static String readSender(@Nullable Bundle message) {
        if (message == null) {
            return null;
        }
        try {
            CharSequence sender = message.getCharSequence(KEY_MESSAGE_SENDER);
            if (sender != null) {
                String text = sender.toString().trim();
                if (!text.isEmpty()) {
                    return text;
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return readPersonSender(message);
            }
        } catch (RuntimeException error) {
            return null;
        }
        return null;
    }

    /** Person 类型发送人的名字，独立成方法以保证低版本机型不加载该 API 的类。 */
    @Nullable
    @RequiresApi(Build.VERSION_CODES.P)
    @SuppressWarnings("deprecation")
    private static String readPersonSender(Bundle message) {
        Parcelable senderParcelable = message.getParcelable(KEY_MESSAGE_SENDER);
        if (!(senderParcelable instanceof Person)) {
            return null;
        }
        CharSequence name = ((Person) senderParcelable).getName();
        if (name == null) {
            return null;
        }
        String text = name.toString().trim();
        return text.isEmpty() ? null : text;
    }

    @Nullable
    private static String firstNonEmpty(@Nullable String... candidates) {
        if (candidates == null) {
            return null;
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isEmpty()) {
                return candidate;
            }
        }
        return null;
    }

    private static final class Message {
        @Nullable
        private final String sender;
        private final String text;
        private final long time;

        Message(@Nullable String sender, String text, long time) {
            this.sender = sender;
            this.text = text;
            this.time = time;
        }
    }
}
