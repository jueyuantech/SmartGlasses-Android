package com.jueyuantech.glasses.scene.prompter;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNUtils;
import com.jueyuantech.venussdk.VNTwin;
import com.jueyuantech.venussdk.bean.VNFile;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jueyuantech.glasses.scene.speech.Speech;
import com.jueyuantech.glasses.scene.speech.api.SpeechCallback;
import com.jueyuantech.glasses.scene.speech.api.SpeechSession;
import com.jueyuantech.glasses.scene.speech.api.SpeechSessionSpec;
import com.jueyuantech.glasses.scene.speech.capture.AudioChannelDescriptor;
import com.jueyuantech.glasses.scene.speech.capture.TwinCaptureSpec;
import com.jueyuantech.glasses.scene.speech.config.SpeechConfigFacade;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextEngineType;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextNodeSpec;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextResult;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextTaskType;
import com.jueyuantech.glasses.scene.speech.process.texttotext.TextToTextResult;
import com.jueyuantech.glasses.scene.speech.session.SpeechError;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.device.H6ClientProvider;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ByteUtils;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.textlayout.TextLayoutResult;
import com.jueyuantech.venussdk.textlayout.VNTextLayout;
import com.jueyuantech.venussdk.bean.FontConfig;
import com.jytekai.floatair.device.ext.prompter.PrompterExtClient;
import com.jytekai.floatair.device.ext.prompter.PrompterExtClient.GetTextLayoutAckParam;
import com.jytekai.floatair.device.ext.prompter.PrompterExtClient.MenuItemPayload;
import com.jytekai.floatair.device.ext.prompter.PrompterExtClient.OnMenuSelectedPayload;
import com.jytekai.floatair.device.ext.prompter.PrompterExtClient.SeekToPayload;
import com.jytekai.floatair.device.ext.prompter.PrompterExtClient.SetStatePayload;
import com.jytekai.floatair.device.ext.prompter.PrompterExtClient.SetTickPayload;
import com.jytekai.floatair.device.ext.prompter.PrompterExtClient.ShowFileListMenuPayload;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class PrompterProService extends Service {
    public static final String ACTION_REMOTE_VIEW_PROMPTER = "com.jueyuantech.glasses.action.REMOTE_VIEW_PROMPTER";
    public static final String ACTION_REMOTE_VIEW_HOME = "com.jueyuantech.glasses.action.REMOTE_VIEW_HOME";
    public static final String ACTION_MODE_CHANGED = "com.jueyuantech.glasses.action.PROMPTER_PRO_MODE_CHANGED";
    public static final String ACTION_REFRESH_FILE_LIST_IF_ACTIVE = "com.jueyuantech.glasses.action.PROMPTER_PRO_REFRESH_FILE_LIST_IF_ACTIVE";
    public static final String ACTION_FOLLOW_CONFIG_CHANGED = "com.jueyuantech.glasses.action.PROMPTER_PRO_FOLLOW_CONFIG_CHANGED";
    public static final String EXTRA_MODE = "extra_mode";

    public interface MeasureCallback {
        void onMeasured(int requestId, String filePath, String displayText, int totalLines, int maxVisibleLines);

        void onMeasureError(int requestId, String filePath);
    }

    public interface RunningDocListener {
        void onRunningDocChanged(@Nullable String filePath);
    }

    public interface TextLayoutParamsCallback {
        void onTextLayoutParamsUpdated(boolean changed, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after);
    }

    public interface RemotePrepareCallback {
        void onPrepared(boolean changed, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after);

        void onError(int code, @Nullable String msg);
    }

    public interface UploadPromptListener {
        void onUploadRequired(@Nullable String filePath);
    }

    public interface PrompterFileListener {
        void onSetPrompterFileSuccess(@Nullable String filePath);

        void onSetPrompterFileError(@Nullable String filePath, int code, @Nullable String msg);
    }

    public interface SeekListener {
        void onSeekChanged(@Nullable String filePath, int startLine, int lineCount);
    }

    public interface FollowHighlightListener {
        void onFollowHighlightChanged(@Nullable String filePath, int startOffset, int endOffset);
    }

    public interface FollowStateListener {
        void onFollowStateChanged(int state, @Nullable String detail);
    }

    public interface RuntimeConfigChangeCallback {
        void onSuccess();

        void onError(int code, @Nullable String msg);
    }

    private interface TextLayoutRequestCallback {
        void onSuccess(boolean changed, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after);

        void onError(int code, @Nullable String msg, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after);
    }

    private interface FontConfigRequestCallback {
        void onSuccess();

        void onError(int code, @Nullable String msg);
    }

    public static final int DEFAULT_TOTAL_WIDTH_PX = 492;
    public static final int DEFAULT_TOTAL_HEIGHT_PX = 360;
    public static final int DEFAULT_LETTER_SPACE_PX = 0;
    public static final int DEFAULT_LINE_SPACE_PX = 8;
    public static final int DEFAULT_TEXT_SIZE_PX = 26;
    public static final int DEFAULT_PADDING_HORIZONTAL_PX = 10;
    public static final int DEFAULT_PADDING_VERTICAL_PX = 10;

    public static final int FONT_SIZE_SMALL_PX = 20;
    public static final int FONT_SIZE_MEDIUM_PX = 26;
    public static final int FONT_SIZE_LARGE_PX = 32;
    public static final int FONT_SIZE_LARGER_PX = 38;
    public static final int FONT_SIZE_LARGEST_PX = 44;

    private static final String MMKV_KEY_TEXT_LAYOUT_ACK = "prompterProTextLayoutAck";
    private static final String PROMPTER_DIR_NAME = "VenusPrompter";
    private static final String VN_DIR = "/jyt_d/apps/prompter";
    private static final int FILE_LIST_MENU_ID = 1;
    private static final int MODE_FOLLOW = 0;
    private static final int MODE_MANUAL = 1;
    private static final int MODE_AUTO = 2;
    private static final int PROMPTER_STATE_PAUSE = 0;
    private static final int PROMPTER_STATE_RUNNING = 1;
    private static final int UPLOAD_PKT_SIZE = 1024;
    private static final int MAX_REMOTE_CHECK_AUTO_UPLOAD_ATTEMPTS = 3;
    private static final int REMOTE_FILE_MISSING_CODE = 14;
    private static final String FOLLOW_SCENE_ID = "prompter_follow";
    private static final String FOLLOW_PROCESSOR_ID = "azure.audio.transcribe";
    private static final String FOLLOW_NODE_ID = "prompter_follow_ch0";
    private static final String FOLLOW_CHANNEL_ID = "ch0";
    private static final String FOLLOW_SOURCE_LANGUAGE_ID = "zh-Hans";
    public static final int FOLLOW_STATE_IDLE = 0;
    public static final int FOLLOW_STATE_STARTING = 1;
    public static final int FOLLOW_STATE_LISTENING = 2;
    public static final int FOLLOW_STATE_WORKING = 3;
    public static final int FOLLOW_STATE_PAUSED = 4;
    public static final int FOLLOW_STATE_ERROR = 5;

    private static final int SEEK_DURATION_ANIMATION_MS = 2000;
    private static final int SEEK_DURATION_RESET = 0;

    private static final int MANUAL_STEP_LINES = 2; // 手动提词模式：滚动的行数，不再按整页滚动，一次只走2行，可分多次翻完一页。
    private static final int MANUAL_STEP_DURATION_MIN_MS = 300;//手动小步长动画的最短时长
    private static final long AUTO_SCROLL_TICK_MS = 500L;//匀速提词：每个 seek 指令的间隔，同时作为单次动画时长，链式拼接出连续滚动。

    private static final long KEEP_ALIVE_INTERVAL_MS = 15_000L;
    private volatile boolean mKeepAliveScheduled = false;
    private final Runnable mKeepAliveRunnable = new Runnable() {
        @Override
        public void run() {
            DeviceManager.getInstance().requestSendKeepAlive();
            mMainHandler.postDelayed(this, KEEP_ALIVE_INTERVAL_MS);
        }
    };

    private final IBinder mBinder = new LocalBinder();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
    private final AtomicInteger mReqSeq = new AtomicInteger(1);
    private final CopyOnWriteArrayList<RunningDocListener> mRunningDocListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<SeekListener> mSeekListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<FollowHighlightListener> mFollowHighlightListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<FollowStateListener> mFollowStateListeners = new CopyOnWriteArrayList<>();
    private final Gson mGson = new Gson();
    private final Map<Integer, String> mFileMenuItemIdToPath = new HashMap<>();

    private volatile String mRunningDocPath;
    private volatile PrompterExtClient mPrompterExtClient;
    private volatile GetTextLayoutAckParam mLastRemoteTextLayoutAck;
    private volatile boolean mFileListMenuSentAfterSetView = false;
    private volatile String mSeekFilePath;
    private volatile String mSeekSourceText;
    private volatile TextLayoutResult mSeekMeasuredLayout;
    private volatile String mTextLayoutFontPath;
    private final AtomicInteger mSeekStartLine = new AtomicInteger(0);
    private final AtomicInteger mSeekLineCount = new AtomicInteger(0);
    private final Object mMeasureLayoutLock = new Object();
    private volatile String mLastMeasureFilePath;
    private volatile TextLayoutResult mLastMeasureLayout;
    private volatile long mLastFollowHighlightMs;
    private volatile int mLastFollowHighlightStart = -1;
    private volatile int mLastFollowHighlightEnd = -1;
    private volatile int mFollowState = FOLLOW_STATE_IDLE;
    @Nullable
    private volatile String mFollowStateDetail;
    private volatile UploadPromptListener mUploadPromptListener;
    private volatile PrompterFileListener mPrompterFileListener;
    private final Object mUploadLock = new Object();
    private volatile String mUploadingFilePath;
    // 熄屏拦截导致 hide 进度条指令被丢弃时登记，亮屏后补发。
    private volatile boolean mPendingHideUploadProgress;
    // 熄屏中断上传的文件路径，亮屏后自动重试；成功或非熄屏错误才停止。
    @Nullable
    private volatile String mPendingRetryAfterScreenOn;
    // 断点续传记录：熄屏时已传到第几个包，亮屏后从这里继续。
    @Nullable
    private volatile File mResumeUploadFile;
    @Nullable
    private volatile String mResumeUploadAbsPath;
    @Nullable
    private volatile VNFile mResumeUploadVnFile;
    private volatile int mResumeUploadPktCount;
    private volatile int mResumeUploadNextPktIndex;
    private volatile String mPendingSetFilePath;
    private volatile int mPendingStartLineForNextSetFile = -1;
    private volatile String mPendingStartLineFilePath;
    private volatile int mFollowInitialCursorLine = -1;
    private volatile String mFollowInitialCursorFilePath;
    private final Object mRemoteCheckAttemptLock = new Object();
    private final Map<String, Integer> mRemoteCheckAutoRetryCounts = new HashMap<>();
    private final AtomicBoolean mDebugRemeasureAfterGetTextLayoutOnce = new AtomicBoolean(false);
    private final Object mPromptTimerLock = new Object();
    private volatile String mPromptTimerDocPath;
    private boolean mPromptTimerRunning;
    private long mPromptTimerStartRealtimeMs;
    private long mPromptTimerElapsedMs;
    private volatile int mPromptSessionMode = -1;
    private volatile SpeechSession mFollowSpeechSession;

    private final Runnable mAutoPagingRunnable = new Runnable() {
        @Override
        public void run() {
            if (!shouldAutoPagingRunNow()) {
                stopAutoPaging();
                return;
            }
            String filePath = mSeekFilePath;
            if (filePath == null || filePath.isEmpty()) {
                stopAutoPaging();
                return;
            }
            mWorker.execute(new Runnable() {
                @Override
                public void run() {
                    if (!shouldAutoPagingRunNow()) {
                        stopAutoPaging();
                        return;
                    }
                    long delayMs = performAutoScrollStep(filePath);
                    if (delayMs > 0) {
                        mMainHandler.postDelayed(mAutoPagingRunnable, delayMs);
                    } else {
                        stopAutoPaging();
                    }
                }
            });
        }
    };
    private final Object mAutoPagingLock = new Object();
    private boolean mAutoPagingRunning;
    private String mAutoScrollSource;
    private int mAutoScrollLine = -1;

    private final Object mFollowLock = new Object();
    private boolean mFollowRunning;
    private FollowAligner mFollowAligner;
    private long mLastFollowSeekMs;
    private int mLastFollowCursorLine = -1;
    private static final long FOLLOW_SEEK_THROTTLE_MS = 250L;
    private volatile int mLastRunningAppliedMode = -1;
    private volatile int mLastFollowSeekOffset = -1;
    private volatile int mLastFollowSeekLength = -1;
    private volatile int mLastFollowSeekTopMaskHeight = -1;
    private volatile int mLastFollowSeekBottomMaskHeight = -1;
    private volatile boolean mFollowSessionResetDone = false;

    private final Object mTickLock = new Object();
    private boolean mTickRunning;
    private volatile int mLastSentState = -1;
    private volatile int mLastSentTick = -1;
    private final Object mRuntimeConfigChangeLock = new Object();
    private boolean mRuntimeConfigChangeInProgress;

    private final Runnable mTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!shouldTickRunNow()) {
                stopTick();
                return;
            }
            long elapsedMs = getPromptElapsedMs();
            int tickSec = (int) Math.max(0L, elapsedMs / 1000L);
            sendTickIfNeeded(tickSec);
            long delay = 1000L - (elapsedMs % 1000L);
            if (delay <= 0L || delay > 1000L) delay = 1000L;
            mMainHandler.postDelayed(mTickRunnable, delay);
        }
    };

    private final PrompterExtClient.Listener mPrompterAppCallback = new PrompterExtClient.Listener() {
        @Override
        public void onTextLayoutAck(GetTextLayoutAckParam ack) {
            handleTextLayoutAckPush(ack);
        }

        @Override
        public void onMenuSelected(OnMenuSelectedPayload selection) {
            handleMenuSelectedPush(selection);
        }

        @Override
        public void onRunningDocChanged(@Nullable String path) {
            if (path == null || path.isEmpty()) {
                setRunningDocPath(null);
            } else {
                setRunningDocPath(path);
            }
        }
    };

    private final DeviceManager.DeviceTouchListener mDeviceTouchListener = new DeviceManager.DeviceTouchListener() {
        @Override
        public void onTouchEvent(int event) {
            if (PrompterProUtils.getMode() != MODE_MANUAL) return;
            String running = getRunningDocPath();
            if (TextUtils.isEmpty(running)) return;
            if (event == 6) {
                seekPrevPage();
            } else if (event == 7) {
                seekNextPage();
            }
        }
    };

    private final SpeechCallback mFollowSpeechCallback = new SpeechCallback() {
        @Override
        public void onSessionStarted(@androidx.annotation.NonNull String sessionId) {
            updateFollowState(FOLLOW_STATE_LISTENING, null);
        }

        @Override
        public void onCaptureReady(@androidx.annotation.NonNull String sessionId, @androidx.annotation.NonNull List<AudioChannelDescriptor> channels) {
            updateFollowState(FOLLOW_STATE_LISTENING, null);
        }

        @Override
        public void onAudioFrame(@androidx.annotation.NonNull String sessionId, @androidx.annotation.NonNull String channelId, @androidx.annotation.NonNull byte[] pcm) {
        }

        @Override
        public void onAudioToTextResult(@androidx.annotation.NonNull String sessionId, @androidx.annotation.NonNull AudioToTextResult result) {
            if (result.getTaskType() != AudioToTextTaskType.TRANSCRIBE) return;
            if (!FOLLOW_CHANNEL_ID.equals(result.getChannelId())) return;
            String filePath = mSeekFilePath;
            if (filePath == null || filePath.isEmpty()) return;
            String segment = result.getTranscribedText();
            boolean isFinal = result.isFinal();
            updateFollowState(FOLLOW_STATE_WORKING, null);
            mWorker.execute(new Runnable() {
                @Override
                public void run() {
                    handleFollowSegment(filePath, segment, isFinal);
                }
            });
        }

        @Override
        public void onTextToTextResult(@androidx.annotation.NonNull String sessionId, @androidx.annotation.NonNull TextToTextResult result) {
        }

        @Override
        public void onError(@androidx.annotation.NonNull String sessionId, @androidx.annotation.NonNull SpeechError error) {
            LogUtil.e("prompterFollow speechError sessionId=" + sessionId
                    + " code=" + error.getCode()
                    + " message=" + error.getMessage());
            mMainHandler.post(new Runnable() {
                @Override
                public void run() {
                    UserPromptHelper.showGenericFailure(
                            getApplicationContext(),
                            "prompter.follow.speechError",
                            error.getCode(),
                            error.getMessage(),
                            R.string.tips_follow_service_failed
                    );
                    stopFollow();
                    updateFollowState(FOLLOW_STATE_ERROR, getString(R.string.tips_follow_service_failed));
                }
            });
        }

        @Override
        public void onSessionClosed(@androidx.annotation.NonNull String sessionId) {
        }
    };

    public class LocalBinder extends Binder {
        public PrompterProService getService() {
            return PrompterProService.this;
        }
    }

    public boolean isRuntimeConfigChangeInProgress() {
        synchronized (mRuntimeConfigChangeLock) {
            return mRuntimeConfigChangeInProgress;
        }
    }

    public void switchModeDuringPrompt(int targetMode, @Nullable RuntimeConfigChangeCallback callback) {
        int safeTarget = PrompterProUtils.clampInt(targetMode, MODE_FOLLOW, MODE_AUTO);
        String filePath = getRunningDocPath();
        if (TextUtils.isEmpty(filePath)) {
            notifyRuntimeConfigChangeError(callback, -1, "prompter not active");
            return;
        }
        if (!beginRuntimeConfigChange()) {
            notifyRuntimeConfigChangeError(callback, -2, "runtime config change already in progress");
            return;
        }

        int currentMode = getEffectivePromptMode();
        if (currentMode == safeTarget) {
            endRuntimeConfigChange();
            notifyRuntimeConfigChangeSuccess(callback);
            return;
        }

        boolean wasRunning = isPromptTimerRunning();
        if (wasRunning) {
            pausePromptTimer();
        }

        final String targetFilePath = filePath;
        mWorker.execute(new Runnable() {
            @Override
            public void run() {
                if (!TextUtils.equals(targetFilePath, getRunningDocPath())) {
                    finishRuntimeConfigChangeWithError(callback, -3, "running document changed");
                    return;
                }
                TextLayoutResult layout = ensureSeekLayoutReady(targetFilePath);
                int anchorLine = resolveRuntimeAnchorLine(layout, currentMode);
                if (!applyModeSwitchWhilePaused(targetFilePath, safeTarget, anchorLine, layout)) {
                    finishRuntimeConfigChangeWithError(callback, -4, "mode switch apply failed");
                    return;
                }
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (wasRunning) {
                            resumePromptTimer();
                        }
                        endRuntimeConfigChange();
                        notifyRuntimeConfigChangeSuccess(callback);
                    }
                });
            }
        });
    }

    public void switchAutoSpeedDuringPrompt(int targetLevel, @Nullable RuntimeConfigChangeCallback callback) {
        int safeTarget = PrompterProUtils.clampInt(targetLevel, 0, Math.max(0, PrompterProUtils.getAutoPageSpeedLevelCount() - 1));
        String filePath = getRunningDocPath();
        if (TextUtils.isEmpty(filePath)) {
            notifyRuntimeConfigChangeError(callback, -1, "prompter not active");
            return;
        }
        if (!beginRuntimeConfigChange()) {
            notifyRuntimeConfigChangeError(callback, -2, "runtime config change already in progress");
            return;
        }

        if (getEffectivePromptMode() != MODE_AUTO) {
            endRuntimeConfigChange();
            notifyRuntimeConfigChangeSuccess(callback);
            return;
        }

        int currentLevel = PrompterProUtils.getAutoPageSpeedLevel();
        if (currentLevel == safeTarget) {
            endRuntimeConfigChange();
            notifyRuntimeConfigChangeSuccess(callback);
            return;
        }

        boolean wasRunning = isPromptTimerRunning();
        if (wasRunning) {
            pausePromptTimer();
        }
        PrompterProUtils.setAutoPageSpeedLevel(safeTarget);
        stopAutoPaging();
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (wasRunning) {
                    resumePromptTimer();
                }
                endRuntimeConfigChange();
                notifyRuntimeConfigChangeSuccess(callback);
            }
        });
    }

    public void switchFollowDisplayConfigDuringPrompt(int targetLines, int targetPosition, @Nullable RuntimeConfigChangeCallback callback) {
        int safeLines = PrompterProUtils.clampInt(targetLines, 2, 4);
        int safePosition = PrompterProUtils.clampInt(targetPosition, PrompterProUtils.FOLLOW_POSITION_TOP, PrompterProUtils.FOLLOW_POSITION_BOTTOM);
        String filePath = getRunningDocPath();
        if (TextUtils.isEmpty(filePath)) {
            notifyRuntimeConfigChangeError(callback, -1, "prompter not active");
            return;
        }
        if (!beginRuntimeConfigChange()) {
            notifyRuntimeConfigChangeError(callback, -2, "runtime config change already in progress");
            return;
        }

        if (getEffectivePromptMode() != MODE_FOLLOW) {
            endRuntimeConfigChange();
            notifyRuntimeConfigChangeSuccess(callback);
            return;
        }

        int currentLines = PrompterProUtils.getFollowHighlightLines();
        int currentPosition = PrompterProUtils.getFollowHighlightPosition();
        if (currentLines == safeLines && currentPosition == safePosition) {
            endRuntimeConfigChange();
            notifyRuntimeConfigChangeSuccess(callback);
            return;
        }

        boolean wasRunning = isPromptTimerRunning();
        final int cursorAnchor;
        synchronized (mFollowLock) {
            cursorAnchor = mLastFollowCursorLine;
        }
        if (wasRunning) {
            pausePromptTimer();
        }

        final String targetFilePath = filePath;
        mWorker.execute(new Runnable() {
            @Override
            public void run() {
                if (!TextUtils.equals(targetFilePath, getRunningDocPath())) {
                    finishRuntimeConfigChangeWithError(callback, -3, "running document changed");
                    return;
                }
                TextLayoutResult layout = ensureSeekLayoutReady(targetFilePath);
                if (layout == null || layout.lines == null || layout.lines.length == 0) {
                    finishRuntimeConfigChangeWithError(callback, -4, "layout rebuild failed");
                    return;
                }
                int anchorLine = cursorAnchor >= 0 ? cursorAnchor : resolveRuntimeAnchorLine(layout, MODE_FOLLOW);
                PrompterProUtils.setFollowHighlightLines(safeLines);
                PrompterProUtils.setFollowHighlightPosition(safePosition);
                mFollowInitialCursorLine = anchorLine;
                mFollowInitialCursorFilePath = targetFilePath;
                mFollowSessionResetDone = false;
                mLastRunningAppliedMode = -1;
                mLastFollowSeekOffset = -1;
                mLastFollowSeekLength = -1;
                mLastFollowSeekTopMaskHeight = -1;
                mLastFollowSeekBottomMaskHeight = -1;
                seekToFollowCursorLineInternal(targetFilePath, anchorLine, layout);
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (wasRunning) {
                            resumePromptTimer();
                        }
                        endRuntimeConfigChange();
                        notifyRuntimeConfigChangeSuccess(callback);
                    }
                });
            }
        });
    }

    public void switchFontLevelDuringPrompt(int targetFontLevel, @Nullable RuntimeConfigChangeCallback callback) {
        int safeTarget = PrompterProUtils.clampInt(targetFontLevel, PrompterProUtils.FONT_LEVEL_MIN, PrompterProUtils.FONT_LEVEL_MAX);
        String filePath = getRunningDocPath();
        if (TextUtils.isEmpty(filePath)) {
            notifyRuntimeConfigChangeError(callback, -1, "prompter not active");
            return;
        }
        if (!beginRuntimeConfigChange()) {
            notifyRuntimeConfigChangeError(callback, -2, "runtime config change already in progress");
            return;
        }

        int currentFontLevel = PrompterProUtils.getFontLevel();
        if (currentFontLevel == safeTarget) {
            endRuntimeConfigChange();
            notifyRuntimeConfigChangeSuccess(callback);
            return;
        }

        boolean wasRunning = isPromptTimerRunning();
        int sessionMode = mPromptSessionMode != -1 ? mPromptSessionMode : PrompterProUtils.getMode();
        int resumeWindowStartLine = mSeekStartLine.get();
        final int resumeCursorLine;
        synchronized (mFollowLock) {
            resumeCursorLine = mLastFollowCursorLine;
        }
        if (wasRunning) {
            pausePromptTimer();
        }

        final String targetFilePath = filePath;
        syncRemoteFontConfigAndRefreshTextLayout(safeTarget, new RemotePrepareCallback() {
            @Override
            public void onPrepared(boolean changed, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after) {
                mWorker.execute(new Runnable() {
                    @Override
                    public void run() {
                        if (!TextUtils.equals(targetFilePath, getRunningDocPath())) {
                            finishRuntimeConfigChangeWithError(callback, -3, "running document changed");
                            return;
                        }

                        mSeekSourceText = null;
                        mSeekMeasuredLayout = null;
                        mLastFollowSeekOffset = -1;
                        mLastFollowSeekLength = -1;
                        mLastFollowSeekTopMaskHeight = -1;
                        mLastFollowSeekBottomMaskHeight = -1;

                        TextLayoutResult layout = ensureSeekLayoutReady(targetFilePath);
                        if (layout == null || layout.lines == null || layout.lines.length == 0) {
                            PrompterProUtils.setFontLevel(safeTarget);
                            finishRuntimeConfigChangeWithError(callback, -4, "layout rebuild failed");
                            return;
                        }

                        boolean restored;
                        if (sessionMode == MODE_FOLLOW) {
                            int anchorLine = resumeCursorLine >= 0 ? resumeCursorLine : resumeWindowStartLine;
                            restored = seekToFollowCursorLineInternal(targetFilePath, anchorLine, layout);
                        } else {
                            int windowLines = layout.maxVisibleLines > 0 ? layout.maxVisibleLines : 1;
                            seekToByLinesInternal(targetFilePath, resumeWindowStartLine, windowLines, layout);
                            restored = true;
                        }

                        PrompterProUtils.setFontLevel(safeTarget);
                        if (!restored) {
                            finishRuntimeConfigChangeWithError(callback, -5, "seek restore failed");
                            return;
                        }

                        mMainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (wasRunning) {
                                    resumePromptTimer();
                                }
                                endRuntimeConfigChange();
                                notifyRuntimeConfigChangeSuccess(callback);
                            }
                        });
                    }
                });
            }

            @Override
            public void onError(int code, @Nullable String msg) {
                finishRuntimeConfigChangeWithError(callback, code, msg);
            }
        });
    }

    public void setUploadPromptListener(@Nullable UploadPromptListener listener) {
        mUploadPromptListener = listener;
    }

    public void setPrompterFileListener(@Nullable PrompterFileListener listener) {
        mPrompterFileListener = listener;
    }

    private boolean beginRuntimeConfigChange() {
        synchronized (mRuntimeConfigChangeLock) {
            if (mRuntimeConfigChangeInProgress) return false;
            mRuntimeConfigChangeInProgress = true;
            return true;
        }
    }

    private void endRuntimeConfigChange() {
        synchronized (mRuntimeConfigChangeLock) {
            mRuntimeConfigChangeInProgress = false;
        }
    }

    private void finishRuntimeConfigChangeWithError(@Nullable RuntimeConfigChangeCallback callback, int code, @Nullable String msg) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                endRuntimeConfigChange();
                notifyRuntimeConfigChangeError(callback, code, msg);
            }
        });
    }

    private void notifyRuntimeConfigChangeSuccess(@Nullable RuntimeConfigChangeCallback callback) {
        if (callback == null) return;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                callback.onSuccess();
            }
        });
    }

    private void notifyRuntimeConfigChangeError(@Nullable RuntimeConfigChangeCallback callback, int code, @Nullable String msg) {
        if (callback == null) return;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                callback.onError(code, msg);
            }
        });
    }

    private int getEffectivePromptMode() {
        return mPromptSessionMode != -1 ? mPromptSessionMode : PrompterProUtils.getMode();
    }

    private int resolveRuntimeAnchorLine(@Nullable TextLayoutResult layout, int currentMode) {
        if (currentMode == MODE_FOLLOW) {
            synchronized (mFollowLock) {
                if (mLastFollowCursorLine >= 0) {
                    return mLastFollowCursorLine;
                }
            }
        }
        int startLine = Math.max(0, mSeekStartLine.get());
        int visibleLines = mSeekLineCount.get();
        if (visibleLines <= 0 && layout != null) {
            visibleLines = layout.maxVisibleLines > 0 ? layout.maxVisibleLines : 1;
        }
        if (visibleLines <= 0) {
            visibleLines = 1;
        }
        int centerOffset = Math.max(0, (visibleLines - 1) / 2);
        int anchorLine = startLine + centerOffset;
        if (layout != null && layout.lines != null && layout.lines.length > 0) {
            anchorLine = clamp(anchorLine, 0, Math.max(0, layout.lines.length - 1));
        }
        return Math.max(0, anchorLine);
    }

    private boolean applyModeSwitchWhilePaused(@Nullable String filePath, int targetMode, int anchorLine, @Nullable TextLayoutResult layout) {
        PrompterProUtils.setMode(targetMode);
        mPromptSessionMode = targetMode;
        mLastRunningAppliedMode = -1;
        if (filePath == null || filePath.isEmpty()) {
            return true;
        }
        if (targetMode == MODE_FOLLOW) {
            int safeAnchorLine = Math.max(0, anchorLine);
            mFollowInitialCursorLine = safeAnchorLine;
            mFollowInitialCursorFilePath = filePath;
            mFollowSessionResetDone = false;
            if (layout != null && layout.lines != null && layout.lines.length > 0) {
                mLastFollowSeekOffset = -1;
                mLastFollowSeekLength = -1;
                mLastFollowSeekTopMaskHeight = -1;
                mLastFollowSeekBottomMaskHeight = -1;
                seekToFollowCursorLineInternal(filePath, safeAnchorLine, layout);
            }
            return true;
        }
        if (layout == null || layout.lines == null || layout.lines.length == 0) {
            return false;
        }
        int totalLines = layout.lines.length;
        int safeAnchorLine = clamp(anchorLine, 0, Math.max(0, totalLines - 1));
        int windowLines = layout.maxVisibleLines > 0 ? layout.maxVisibleLines : 1;
        int windowStart = resolveManualAutoWindowStart(safeAnchorLine, totalLines, windowLines);
        seekToByLinesInternal(filePath, windowStart, windowLines, layout);
        return true;
    }

    public void uploadFileToDevice(@Nullable String filePath) {
        if (filePath == null || filePath.isEmpty()) return;
        File f = new File(filePath);
        if (!f.exists() || !f.isFile()) return;
        uploadFileToDeviceInternal(f);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return mBinder;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_REMOTE_VIEW_PROMPTER.equals(action)) {
                onRemotePrompterViewShown();
            } else if (ACTION_REMOTE_VIEW_HOME.equals(action)) {
                onRemoteHomeViewShown();
            } else if (ACTION_REFRESH_FILE_LIST_IF_ACTIVE.equals(action)) {
                refreshFileListMenuIfRemotePrompterActive();
            } else if (ACTION_MODE_CHANGED.equals(action)) {
                int requested = intent.getIntExtra(EXTRA_MODE, PrompterProUtils.getMode());
                if (isFollowInProgress() && requested != MODE_FOLLOW) {
                    PrompterProUtils.setMode(MODE_FOLLOW);
                    applyModeForCurrentState();
                    return START_STICKY;
                }
                applyModeForCurrentState();
            } else if (ACTION_FOLLOW_CONFIG_CHANGED.equals(action)) {
                reapplyFollowHighlightConfigIfNeeded();
                synchronized (mFollowLock) {
                    if (mFollowAligner != null) {
                        String text = mFollowAligner.textSnapshot();
                        int ptr = mFollowAligner.getDocPtr();
                        mFollowAligner = new FollowAligner(text);
                        mFollowAligner.seekToChar(ptr);
                    }
                }
            }
        }
        return START_STICKY;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        PrompterProUtils.getMode();
        restoreLastTextLayoutAck();
        ensureDefaultTextLayoutAck();
        DeviceManager.getInstance().addDeviceTouchListener(mDeviceTouchListener);
        DeviceManager.getInstance().addDeviceStatusListener(mDeviceStatusListener);
    }

    private final DeviceManager.DeviceStatusListener mDeviceStatusListener =
            new DeviceManager.DeviceStatusListener() {
                @Override
                public void onSysStateChanged(int sysState) {
                    // 熄屏时被拦截的 hide 进度条指令，亮屏后补发一次。
                    if (sysState == VNConstant.SysState.SCREEN_OFF) return;
                    if (mPendingHideUploadProgress) {
                        mPendingHideUploadProgress = false;
                        DeviceManager.getInstance().requestSetUploadProgressVisible(0, null);
                        LogUtil.i("prompter: rehide upload progress after screen on");
                    }
                    // 熄屏中断的上传，每次亮屏都自动重试；有断点记录就续传，否则从头传。
                    // 只在提词页仍在前台时重试；用户已退出则放弃。
                    final String retryPath = mPendingRetryAfterScreenOn;
                    final File resumeFile = mResumeUploadFile;
                    final String resumeAbsPath = mResumeUploadAbsPath;
                    final VNFile resumeVnFile = mResumeUploadVnFile;
                    final int resumePktCount = mResumeUploadPktCount;
                    final int resumeNextPktIndex = mResumeUploadNextPktIndex;
                    if (retryPath != null) {
                        mMainHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (!PrompterProLiveActivity.isLiveActivityForeground()) {
                                    LogUtil.i("prompter: skip auto retry, live activity not foreground file=" + retryPath);
                                    return;
                                }
                                if (resumeFile != null && resumeAbsPath != null
                                        && resumeVnFile != null && resumeNextPktIndex > 0) {
                                    LogUtil.i("prompter: resume upload from pkt "
                                            + (resumeNextPktIndex + 1) + "/" + resumePktCount
                                            + " file=" + resumeAbsPath);
                                    // 熄屏后眼镜端 view 已回 home，续传成功前先切回 prompter，
                                    // 否则 setPrompterFile 成功但眼镜端仍显示首页。
                                    setViewPrompter(false);
                                    DeviceManager.getInstance().requestSetUploadProgressVisible(1, null);
                                    uploadH6FilePkt(resumeFile, resumeAbsPath, resumeVnFile,
                                            resumePktCount, resumeNextPktIndex);
                                } else {
                                    LogUtil.i("prompter: auto retry upload after screen on file=" + retryPath);
                                    startPrompterFile(retryPath);
                                }
                            }
                        }, 800);
                    }
                }

                @Override
                public void onChargeStateChanged(int chargeState) {
                }

                @Override
                public void onBatteryChanged(int battery) {
                }

                @Override
                public void onViewChanged(int venusView) {
                }

                @Override
                public void onResourceErr() {
                }
            };

    private void startKeepAliveTimer() {
        if (mKeepAliveScheduled) {
            return;
        }
        mKeepAliveScheduled = true;
        DeviceManager.getInstance().requestSendKeepAlive();
        mMainHandler.removeCallbacks(mKeepAliveRunnable);
        mMainHandler.postDelayed(mKeepAliveRunnable, KEEP_ALIVE_INTERVAL_MS);
        LogUtil.i("PrompterProService keep-alive timer started");
    }

    private void stopKeepAliveTimer() {
        if (!mKeepAliveScheduled) {
            return;
        }
        mKeepAliveScheduled = false;
        mMainHandler.removeCallbacks(mKeepAliveRunnable);
        LogUtil.i("PrompterProService keep-alive timer stopped");
    }

    private void onRemotePrompterViewShown() {
        ensurePrompterAppRegistered();
        mFileListMenuSentAfterSetView = true;
        setFileListMenu();
        syncRemoteFontConfigAndRefreshTextLayout(null);
        startKeepAliveTimer();
        DeviceManager.getInstance().requestSetScreenOnScope(1, null);
    }

    private void onRemoteHomeViewShown() {
        stopKeepAliveTimer();
        mFileListMenuSentAfterSetView = false;
        setRunningDocPath(null);
        mSeekFilePath = null;
        mSeekSourceText = null;
        mSeekMeasuredLayout = null;
        mSeekStartLine.set(0);
        mSeekLineCount.set(0);
        mLastRunningAppliedMode = -1;
        mFollowInitialCursorLine = -1;
        mFollowInitialCursorFilePath = null;
        mFollowSessionResetDone = false;
        clearFollowHighlight(null);
        applyModeForCurrentState();
    }

    public void refreshFileListMenuIfRemotePrompterActive() {
        int activeViewId = DeviceManager.getInstance().getCurrentRemoteViewId();
        if (activeViewId != VNConstant.View.PROMPTER) {
            LogUtil.i("skip refreshFileListMenu activeViewId=" + activeViewId);
            return;
        }
        setFileListMenu();
    }

    public static int fontSizePxForLevel(int level) {
        if (level <= 0) return FONT_SIZE_SMALL_PX;
        if (level == 1) return FONT_SIZE_MEDIUM_PX;
        if (level == 2) return FONT_SIZE_LARGE_PX;
        if (level == 3) return FONT_SIZE_LARGER_PX;
        return FONT_SIZE_LARGEST_PX;
    }

    public void setViewPrompter() {
        setViewPrompter(true);
    }

    public void setViewPrompter(boolean sendFileListMenu) {
        setViewPrompter(sendFileListMenu, null);
    }

    public void setViewPrompter(boolean sendFileListMenu, @Nullable RemotePrepareCallback cb) {
        try {
            DeviceManager.getInstance().requestSetView(VNConstant.View.PROMPTER, new VNCommonCallBack<Void>() {
                @Override
                public void onDelivered() {
                }

                @Override
                public void onSuccess(Void unused) {
                    mMainHandler.post(() -> {
                        startKeepAliveTimer();
                        if (sendFileListMenu && !mFileListMenuSentAfterSetView) {
                            mFileListMenuSentAfterSetView = true;
                            setFileListMenu();
                        }
                        syncRemoteFontConfigAndRefreshTextLayout(cb);
                    });
                    DeviceManager.getInstance().requestSetScreenOnScope(1, null);
                }

                @Override
                public void onError(int code, String msg) {
                    mMainHandler.post(() -> notifyRemotePrepareSetViewError(cb, code, msg));
                }
            });
        } catch (Throwable ignored) {
            notifyRemotePrepareSetViewError(cb, -1, ignored.getMessage());
        }
    }

    public void refreshTextLayoutParams() {
        refreshTextLayoutParams(null);
    }

    public void refreshTextLayoutParams(@Nullable TextLayoutParamsCallback cb) {
        requestGetTextLayout(cb);
    }

    private void syncRemoteFontConfigAndRefreshTextLayout(@Nullable RemotePrepareCallback cb) {
        syncRemoteFontConfigAndRefreshTextLayout(PrompterProUtils.getFontLevel(), cb);
    }

    private void syncRemoteFontConfigAndRefreshTextLayout(int fontLevel, @Nullable RemotePrepareCallback cb) {
        mDebugRemeasureAfterGetTextLayoutOnce.set(true);
        requestSetFontConfig(fontLevel, new FontConfigRequestCallback() {
            @Override
            public void onSuccess() {
                requestGetTextLayoutInternal(new TextLayoutRequestCallback() {
                    @Override
                    public void onSuccess(boolean changed, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after) {
                        notifyRemotePrepareSuccess(cb, changed, before, after);
                    }

                    @Override
                    public void onError(int code, @Nullable String msg, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after) {
                        notifyRemotePrepareError(cb, code, msg);
                    }
                });
            }

            @Override
            public void onError(int code, @Nullable String msg) {
                notifyRemotePrepareError(cb, code, msg);
            }
        });
    }

    private void requestSetFontConfig(int fontLevel, @Nullable FontConfigRequestCallback cb) {
        FontConfig fontConfig = new FontConfig();
        int fontSizePx = fontSizePxForLevel(fontLevel);
        fontConfig.setWeight(fontSizePx);
        fontConfig.setWordSpace(DEFAULT_LETTER_SPACE_PX);
        fontConfig.setRowSpace(DEFAULT_LINE_SPACE_PX);
        PrompterExtClient client = getPrompterExtClient();
        if (client == null) {
            if (cb != null) {
                cb.onError(-1, "prompter app unavailable");
            }
            return;
        }
        client.sendSetFontConfig(fontConfig, new PrompterExtClient.RequestCallback<Object>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(@Nullable Object data) {
                LogUtil.i("setFontConfig ack textSizePx=" + fontSizePx
                        + " wordSpacePx=" + DEFAULT_LETTER_SPACE_PX
                        + " rowSpacePx=" + DEFAULT_LINE_SPACE_PX);
                if (cb != null) {
                    cb.onSuccess();
                }
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("setFontConfig error code=" + code + " msg=" + msg);
                if (cb != null) {
                    cb.onError(code, msg);
                }
            }
        });
    }

    private void notifyRemotePrepareSuccess(@Nullable RemotePrepareCallback cb, boolean changed, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after) {
        if (cb == null) return;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onPrepared(changed, before, after);
            }
        });
    }

    private void notifyRemotePrepareError(@Nullable RemotePrepareCallback cb, int code, @Nullable String msg) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (cb != null) {
                    cb.onError(code, msg);
                    return;
                }
                UserPromptHelper.showGenericFailure(
                        getApplicationContext(),
                        "prompter.remotePrepare",
                        code,
                        msg,
                        R.string.tips_remote_config_sync_failed
                );
            }
        });
    }

    private void notifyRemotePrepareSetViewError(@Nullable RemotePrepareCallback cb, int code, @Nullable String msg) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (cb != null) {
                    cb.onError(code, msg);
                    return;
                }
                showSetViewError(code, msg);
            }
        });
    }

    public void setViewHome() {
        try {
            DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, new VNCommonCallBack<Void>() {
                @Override
                public void onDelivered() {
                }

                @Override
                public void onSuccess(Void unused) {
                    mMainHandler.post(() -> {
                        stopKeepAliveTimer();
                        setRunningDocPath(null);
                    });
                }

                @Override
                public void onError(int code, String msg) {
                    mMainHandler.post(() -> showSetViewError(code, msg));
                }
            });
        } catch (Throwable ignored) {
            showSetViewError(-1, ignored.getMessage());
        }
    }

    private void showSetViewError(int code, @Nullable String msg) {
        UserPromptHelper.showSetViewFailure(getApplicationContext(), "prompter.setView", code, msg);
    }

    public void beginPromptSession(@Nullable String filePath) {
        if (filePath == null || filePath.isEmpty()) return;
        synchronized (mPromptTimerLock) {
            mPromptTimerDocPath = filePath;
            mPromptTimerElapsedMs = 0L;
            mPromptTimerStartRealtimeMs = SystemClock.elapsedRealtime();
            mPromptTimerRunning = true;
        }
        applyModeForCurrentState();
    }

    public void pausePromptTimer() {
        synchronized (mPromptTimerLock) {
            if (!mPromptTimerRunning) return;
            long now = SystemClock.elapsedRealtime();
            mPromptTimerElapsedMs = mPromptTimerElapsedMs + Math.max(0L, now - mPromptTimerStartRealtimeMs);
            mPromptTimerRunning = false;
        }
        applyModeForCurrentState();
    }

    public void resumePromptTimer() {
        synchronized (mPromptTimerLock) {
            if (mPromptTimerRunning) return;
            if (mPromptTimerDocPath == null || mPromptTimerDocPath.isEmpty()) return;
            mPromptTimerStartRealtimeMs = SystemClock.elapsedRealtime();
            mPromptTimerRunning = true;
        }
        applyModeForCurrentState();
    }

    public void endPromptSession() {
        synchronized (mPromptTimerLock) {
            mPromptTimerDocPath = null;
            mPromptTimerRunning = false;
            mPromptTimerStartRealtimeMs = 0L;
            mPromptTimerElapsedMs = 0L;
        }
        mLastRunningAppliedMode = -1;
        mFollowInitialCursorLine = -1;
        mFollowInitialCursorFilePath = null;
        mFollowSessionResetDone = false;
        applyModeForCurrentState();
    }

    public boolean isPromptTimerRunning() {
        synchronized (mPromptTimerLock) {
            return mPromptTimerRunning;
        }
    }

    public long getPromptElapsedMs() {
        synchronized (mPromptTimerLock) {
            long elapsed = mPromptTimerElapsedMs;
            if (mPromptTimerRunning) {
                long now = SystemClock.elapsedRealtime();
                elapsed = elapsed + Math.max(0L, now - mPromptTimerStartRealtimeMs);
            }
            return Math.max(0L, elapsed);
        }
    }

    public void remeasureSeekLayout(@Nullable String filePath) {
        if (filePath == null || filePath.isEmpty()) return;
        mWorker.execute(new Runnable() {
            @Override
            public void run() {
                preloadSeekLayout(filePath);
            }
        });
    }

    private boolean tryAcquireRemoteCheckAutoUploadChance(@Nullable String filePath) {
        if (filePath == null || filePath.isEmpty()) return false;
        synchronized (mRemoteCheckAttemptLock) {
            Integer count = mRemoteCheckAutoRetryCounts.get(filePath);
            int next = count != null ? (count + 1) : 1;
            if (next > MAX_REMOTE_CHECK_AUTO_UPLOAD_ATTEMPTS) {
                return false;
            }
            mRemoteCheckAutoRetryCounts.put(filePath, next);
            return true;
        }
    }

    private void clearRemoteCheckAutoUploadAttempts(@Nullable String filePath) {
        if (filePath == null || filePath.isEmpty()) return;
        synchronized (mRemoteCheckAttemptLock) {
            mRemoteCheckAutoRetryCounts.remove(filePath);
        }
    }

    /**
     * 提词启动入口：先用 isFileExist 判断设备端是否已存在该文件。
     * - 已存在：直接发送 setPrompterFile 指令（setPrompterFileInternal + 后续 seekTo）。
     * - 不存在/返回 onError：触发上传，并按同一文件最多 3 次自动重试做保护，避免异常情况下循环上传。
     */
    public void startPrompterFile(@Nullable String filePath) {
        if (filePath == null || filePath.isEmpty()) return;
        File file = new File(filePath);
        if (!file.exists() || !file.isFile()) return;
        mPendingSetFilePath = filePath;
        LogUtil.i("startPrompterFile remoteCheck begin file=" + filePath + " remoteDir=" + VN_DIR);

        VNCommonCallBack<Void> cb = new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                if (!TextUtils.equals(filePath, mPendingSetFilePath)) return;
                LogUtil.i("startPrompterFile remoteCheck success file=" + filePath + " action=setPrompterFile");
                clearRemoteCheckAutoUploadAttempts(filePath);
                setPrompterFileInternal(filePath, true);
            }

            @Override
            public void onError(int code, String msg) {
                if (!TextUtils.equals(filePath, mPendingSetFilePath)) return;
                boolean remoteMissing = isRemoteFileMissing(code, msg);
                LogUtil.i("startPrompterFile remoteCheck error file=" + filePath
                        + " code=" + code + " msg=" + msg
                        + " reason=" + (remoteMissing ? "missing" : "check_failed")
                        + " action=upload");
                if (!tryAcquireRemoteCheckAutoUploadChance(filePath)) {
                    String safeMsg = msg != null ? msg : "";
                    notifySetPrompterFileError(filePath, code, "isFileExist失败，超过自动重试次数(" + MAX_REMOTE_CHECK_AUTO_UPLOAD_ATTEMPTS + ") " + safeMsg);
                    return;
                }
                if (remoteMissing) {
                    LogUtil.i("startPrompterFile remote missing -> upload file=" + filePath);
                }
                uploadFileToDeviceInternal(file);
            }
        };

        DeviceManager.getInstance().requestIsFileExist(file, VN_DIR, cb);
    }

    public void startPrompterFileWithStartLine(@Nullable String filePath, int startLine0Based) {
        if (filePath == null || filePath.isEmpty()) return;
        int safeLine = startLine0Based < 0 ? 0 : startLine0Based;
        mPendingStartLineForNextSetFile = safeLine;
        mPendingStartLineFilePath = filePath;
        mFollowInitialCursorLine = safeLine;
        mFollowInitialCursorFilePath = filePath;
        mFollowSessionResetDone = false;
        startPrompterFile(filePath);
    }

    private int consumePendingStartLine(@Nullable String filePath) {
        if (filePath == null) {
            mPendingStartLineForNextSetFile = -1;
            mPendingStartLineFilePath = null;
            return 0;
        }
        if (mPendingStartLineForNextSetFile < 0) {
            return 0;
        }
        if (!TextUtils.equals(filePath, mPendingStartLineFilePath)) {
            mPendingStartLineForNextSetFile = -1;
            mPendingStartLineFilePath = null;
            return 0;
        }
        int v = mPendingStartLineForNextSetFile;
        mPendingStartLineForNextSetFile = -1;
        mPendingStartLineFilePath = null;
        return Math.max(0, v);
    }

    private int peekPendingStartLine(@Nullable String filePath) {
        if (filePath == null) return 0;
        if (mPendingStartLineForNextSetFile < 0) return 0;
        if (!TextUtils.equals(filePath, mPendingStartLineFilePath)) return 0;
        return Math.max(0, mPendingStartLineForNextSetFile);
    }

    private boolean isRemoteFileMissing(int code, @Nullable String msg) {
        if (code == REMOTE_FILE_MISSING_CODE) {
            return true;
        }
        if (msg == null || msg.isEmpty()) {
            return false;
        }
        return msg.toLowerCase().contains("file not exist");
    }

    private int setPrompterFileInternal(@Nullable String filePath, boolean preloadSeekLayoutAsync) {
        if (filePath == null || filePath.isEmpty()) return -1;
        File file = new File(filePath);
        if (!file.exists() || !file.isFile()) return -2;

        VNFile vnFile = VNUtils.initVNFile(file, VN_DIR);
        if (vnFile == null) return -3;

        boolean keepSeekCache = !preloadSeekLayoutAsync
                && filePath.equals(mSeekFilePath)
                && mSeekSourceText != null
                && mSeekMeasuredLayout != null;

        final int pendingStartLine = consumePendingStartLine(filePath);
        mFollowSessionResetDone = false;

        mSeekFilePath = filePath;
        mLastRunningAppliedMode = -1;
        synchronized (mFollowLock) {
            mFollowAligner = null;
            mLastFollowSeekMs = 0L;
            mLastFollowCursorLine = -1;
        }
        mLastFollowSeekOffset = -1;
        mLastFollowSeekLength = -1;
        mLastFollowSeekTopMaskHeight = -1;
        mLastFollowSeekBottomMaskHeight = -1;
        if (!keepSeekCache) {
            mSeekSourceText = null;
            mSeekMeasuredLayout = null;
        }
        mSeekStartLine.set(Math.max(0, pendingStartLine));
        mSeekLineCount.set(0);

        PrompterExtClient client = getPrompterExtClient();
        if (client == null) {
            return -1;
        }
        client.sendSetPrompterFile(vnFile, new PrompterExtClient.RequestCallback<Object>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(@Nullable Object data) {
                Object resp = data;
                String respStr = resp != null ? String.valueOf(resp) : "";
                LogUtil.i("setPrompterFile ack data=" + respStr);
                clearRemoteCheckAutoUploadAttempts(filePath);
                setRunningDocPath(filePath);
                notifySetPrompterFileSuccess(filePath);
                mWorker.execute(new Runnable() {
                    @Override
                    public void run() {
                        if (!filePath.equals(mSeekFilePath)) return;
                        TextLayoutResult layout = ensureSeekLayoutReady(filePath);
                        String sourceText = mSeekSourceText;
                        if (layout == null || sourceText == null || layout.lines == null || layout.lines.length == 0) {
                            seekTo(0, 0, SEEK_DURATION_RESET);
                            mSeekStartLine.set(0);
                            mSeekLineCount.set(0);
                            notifySeekChanged(filePath, 0, 0);
                            return;
                        }
                        int totalLines = layout.lines.length;
                        int windowLines = layout.maxVisibleLines > 0 ? layout.maxVisibleLines : 1;
                        int startLine = pendingStartLine;
                        if (startLine < 0) startLine = 0;
                        if (startLine >= totalLines && totalLines > 0) {
                            int maxStart = Math.max(0, totalLines - windowLines);
                            startLine = Math.min(startLine, maxStart);
                        }
                        startLine = clamp(startLine, 0, Math.max(0, totalLines - 1));
                        int mode = mPromptSessionMode != -1 ? mPromptSessionMode : PrompterProUtils.getMode();
                        if (mode == MODE_FOLLOW) {
                            int safeStart = clamp(startLine, 0, Math.max(0, totalLines - 1));
                            int safeLines = Math.min(windowLines, Math.max(1, totalLines - safeStart));
                            mSeekStartLine.set(safeStart);
                            mSeekLineCount.set(safeLines);
                            notifySeekChanged(filePath, safeStart, safeLines);
                        } else {
                            int windowStart = resolveManualAutoWindowStart(startLine, totalLines, windowLines);
                            seekToByLinesInternal(filePath, windowStart, windowLines, layout);
                        }
                    }
                });
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("setPrompterFile error code=" + code + " msg=" + msg);
                notifySetPrompterFileError(filePath, code, msg);
            }
        });
        if (preloadSeekLayoutAsync) {
            mWorker.execute(new Runnable() {
                @Override
                public void run() {
                    preloadSeekLayout(filePath);
                }
            });
        }
        return 1;
    }

    public void seekPrevPage() {
        seekByPageDelta(-1);
    }

    public void seekNextPage() {
        seekByPageDelta(1);
    }

    private void seekByPageDelta(int pageDelta) {
        String filePath = mSeekFilePath;
        if (filePath == null || filePath.isEmpty()) return;
        mWorker.execute(new Runnable() {
            @Override
            public void run() {
                TextLayoutResult layout = ensureSeekLayoutReady(filePath);
                String sourceText = mSeekSourceText;
                if (layout == null || sourceText == null || layout.lines == null || layout.lines.length == 0)
                    return;

                int windowLines = layout.maxVisibleLines > 0 ? layout.maxVisibleLines : 1;
                int sessionMode = mPromptSessionMode != -1 ? mPromptSessionMode : PrompterProUtils.getMode();
                int stepLines;
                int animDurationMs;
                if (sessionMode == MODE_MANUAL) {
                    // 手动提词：一次只滚动几行，可分多次翻完一页；动画随行数缩短，更平滑跟手
                    stepLines = computeManualStepLines(windowLines);
                    animDurationMs = computeManualStepDurationMs(windowLines, stepLines);
                } else {
                    // 匀速提词等其它模式：保持原整页步进与动画时长
                    stepLines = computeManualAutoPageStepLines(windowLines);
                    animDurationMs = SEEK_DURATION_ANIMATION_MS;
                }
                int startLine = mSeekStartLine.get() + (pageDelta * stepLines);
                seekToByLinesInternal(filePath, startLine, windowLines, layout, animDurationMs);
            }
        });
    }

    private void preloadSeekLayout(String filePath) {
        if (filePath == null || filePath.isEmpty()) return;
        if (!filePath.equals(mSeekFilePath)) return;
        String source = PrompterProUtils.readUtf8Text(filePath);
        if (source == null) return;
        mSeekSourceText = source;
        GetTextLayoutAckParam ack = mLastRemoteTextLayoutAck;
        int fontSizePx = (ack != null && ack.textSizePx > 0) ? ack.textSizePx : FONT_SIZE_MEDIUM_PX;
        mSeekMeasuredLayout = measureTextLayout(source, fontSizePx, ack);
    }

    private TextLayoutResult ensureSeekLayoutReady(String filePath) {
        if (filePath == null || filePath.isEmpty()) return null;
        if (!filePath.equals(mSeekFilePath)) return null;
        TextLayoutResult layout = mSeekMeasuredLayout;
        String source = mSeekSourceText;
        if (layout != null && source != null) return layout;
        preloadSeekLayout(filePath);
        return mSeekMeasuredLayout;
    }

    private void seekToByLinesInternal(@Nullable String filePath, int startLine, int windowLines, TextLayoutResult layout) {
        seekToByLinesInternal(filePath, startLine, windowLines, layout, SEEK_DURATION_ANIMATION_MS);
    }

    private void seekToByLinesInternal(@Nullable String filePath, int startLine, int windowLines, TextLayoutResult layout, int animDurationMs) {
        if (layout == null || layout.lines == null || layout.lines.length == 0) return;

        int safeWindowLines = windowLines > 0 ? windowLines : (layout.maxVisibleLines > 0 ? layout.maxVisibleLines : 1);
        int totalLines = layout.lines.length;
        int maxStart = Math.max(0, totalLines - safeWindowLines);
        int safeStart = clamp(startLine, 0, maxStart);
        int safeLines = Math.min(safeWindowLines, totalLines - safeStart);
        int[] range = layout.windowUtf8Range(safeStart, safeLines);
        int offset = range != null && range.length > 0 ? range[0] : 0;
        int length = range != null && range.length > 1 ? range[1] : 0;
        mSeekStartLine.set(safeStart);
        mSeekLineCount.set(safeLines);
        MaskHeights masks = computeMaskHeightsForManualOrAuto(layout, safeStart, safeLines, safeWindowLines);
        int duration = animDurationMs > 0 ? animDurationMs : SEEK_DURATION_ANIMATION_MS;
        seekTo(offset, length, masks.topMaskHeight, masks.bottomMaskHeight, duration);
        notifySeekChanged(filePath, safeStart, safeLines);
    }

    public void addSeekListener(SeekListener listener) {
        if (listener == null) return;
        mSeekListeners.addIfAbsent(listener);
        String filePath = mSeekFilePath;
        if (filePath != null && !filePath.isEmpty()) {
            notifySeekChanged(filePath, mSeekStartLine.get(), mSeekLineCount.get());
        }
    }

    public void removeSeekListener(SeekListener listener) {
        if (listener == null) return;
        mSeekListeners.remove(listener);
    }

    private void notifySeekChanged(@Nullable String filePath, int startLine, int lineCount) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (SeekListener l : mSeekListeners) {
                    l.onSeekChanged(filePath, startLine, lineCount);
                }
            }
        });
    }

    public void addFollowHighlightListener(FollowHighlightListener listener) {
        if (listener == null) return;
        mFollowHighlightListeners.addIfAbsent(listener);
        String filePath = mSeekFilePath;
        if (filePath != null && !filePath.isEmpty() && mLastFollowHighlightStart >= 0 && mLastFollowHighlightEnd > mLastFollowHighlightStart) {
            notifyFollowHighlightChanged(filePath, mLastFollowHighlightStart, mLastFollowHighlightEnd);
        }
    }

    public void removeFollowHighlightListener(FollowHighlightListener listener) {
        if (listener == null) return;
        mFollowHighlightListeners.remove(listener);
    }

    public void addFollowStateListener(FollowStateListener listener) {
        if (listener == null) return;
        mFollowStateListeners.addIfAbsent(listener);
        notifyFollowStateChanged(mFollowState, mFollowStateDetail);
    }

    public void removeFollowStateListener(FollowStateListener listener) {
        if (listener == null) return;
        mFollowStateListeners.remove(listener);
    }

    public int getFollowState() {
        return mFollowState;
    }

    @Nullable
    public String getFollowStateDetail() {
        return mFollowStateDetail;
    }

    private void notifyFollowHighlightChanged(@Nullable String filePath, int startOffset, int endOffset) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (FollowHighlightListener l : mFollowHighlightListeners) {
                    l.onFollowHighlightChanged(filePath, startOffset, endOffset);
                }
            }
        });
    }

    private void updateFollowState(int state, @Nullable String detail) {
        boolean changed = mFollowState != state || !TextUtils.equals(mFollowStateDetail, detail);
        mFollowState = state;
        mFollowStateDetail = detail;
        if (changed) {
            notifyFollowStateChanged(state, detail);
        }
    }

    private void notifyFollowStateChanged(int state, @Nullable String detail) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (FollowStateListener l : mFollowStateListeners) {
                    l.onFollowStateChanged(state, detail);
                }
            }
        });
    }

    private void seekTo(int offset, int length, int duration) {
        int topMaskHeight = 0;
        int bottomMaskHeight = mLastRemoteTextLayoutAck != null ? mLastRemoteTextLayoutAck.totalHeightPx : 0;
        seekTo(offset, length, topMaskHeight, bottomMaskHeight, duration);
    }

    private void seekTo(int offset, int length, int topMaskHeight, int bottomMaskHeight, int duration) {
        PrompterExtClient client = getPrompterExtClient();
        if (client == null) {
            return;
        }
        client.sendSeekTo(new SeekToPayload(offset, length, topMaskHeight, bottomMaskHeight, duration), null);
    }

    private static final class MaskHeights {
        final int topMaskHeight;
        final int bottomMaskHeight;

        MaskHeights(int topMaskHeight, int bottomMaskHeight) {
            this.topMaskHeight = topMaskHeight;
            this.bottomMaskHeight = bottomMaskHeight;
        }
    }

    private int computeManualAutoPageStepLines(int windowLines) {
        int n = windowLines > 0 ? windowLines : 1;
        return Math.max(1, n - 2);
    }

    /**
     * 手动提词每次滚动行数：固定走几行，并按可见行数做下限保护。
     */
    private int computeManualStepLines(int windowLines) {
        int n = windowLines > 0 ? windowLines : 1;
        int step = Math.min(MANUAL_STEP_LINES, n);
        return Math.max(1, step);
    }

    /**
     * 手动小步长动画时长：以整页 SEEK_DURATION_ANIMATION_MS为基准，按本次实际滚动行数等比缩放
     */
    private int computeManualStepDurationMs(int windowLines, int stepLines) {
        int n = windowLines > 0 ? windowLines : 1;
        int s = Math.max(1, stepLines);
        long ms = Math.round((float) SEEK_DURATION_ANIMATION_MS * s / n);
        ms = Math.max(MANUAL_STEP_DURATION_MIN_MS, Math.min(SEEK_DURATION_ANIMATION_MS, ms));
        return (int) ms;
    }

    private int resolveManualAutoWindowStart(int bodyStartLine, int totalLines, int windowLines) {
        int lines = Math.max(0, totalLines);
        int n = windowLines > 0 ? windowLines : 1;
        int safeBody = clamp(bodyStartLine, 0, Math.max(0, lines - 1));
        int desiredWindow = safeBody > 0 ? safeBody - 1 : 0;
        int maxWindow = Math.max(0, lines - n);
        return clamp(desiredWindow, 0, maxWindow);
    }

    /**
     * Follow 模式：计算高亮块上方预览行数 historyLines。
     * 策略 ——「上留1行 / 居中偏上 / 下留1行」：
     * 1. 上档(TOP)：高亮首行(1基) = 2，即上方保留 1 行前文预览
     * 2. 中档(CENTER)：高亮首行(1基) = floor((n - hl) / 2) + 1，整体居中；无法严格居中时偏上
     * 3. 下档(BOTTOM)：下方保留 1 行后文预览
     *    → 高亮末行(1基，闭) = n - 1 → 首行 = n - hl
     * 4. 所有档位最终 clamp 到 [1, n - hl + 1]
     *    historyLines = clamp(首行 - 1, 0, n - hl)
     *
     * 冲突处理（物理空间不足导致档位位置重复时）：
     *  - 下档：宁可与其他档位位置重合，也不得贴底（必须保下方 1 行）
     *  - 中档：宁可与上档重合，也必须保持偏上（不向下降级拉开差异）
     *  - 单调性仍保证：上 ≤ 中 ≤ 下
     *
     * 例 n=5 hl=2：上=第2~3行 / 中=第2~3行 / 下=第3~4行
     * 例 n=9 hl=3：上=第2~4行 / 中=第4~6行 / 下=第6~8行
     */
    private int resolveFollowHistoryLines(int windowLines, int highlightLines, int position) {
        int n = windowLines > 0 ? windowLines : 1;
        int hl = highlightLines > 0 ? highlightLines : 1;
        if (n <= hl) return 0;
        int safePos = PrompterProUtils.clampInt(
                position,
                PrompterProUtils.FOLLOW_POSITION_TOP,
                PrompterProUtils.FOLLOW_POSITION_BOTTOM
        );
        int maxFirst1Based = Math.max(1, n - hl + 1);
        int firstLine1Based;
        if (safePos == PrompterProUtils.FOLLOW_POSITION_TOP) {
            firstLine1Based = 2;
        } else if (safePos == PrompterProUtils.FOLLOW_POSITION_BOTTOM) {
            firstLine1Based = n - hl;
            if (firstLine1Based < 1) firstLine1Based = 1;
        } else {
            firstLine1Based = (n - hl) / 2 + 1;
        }
        int safeFirst1Based = PrompterProUtils.clampInt(firstLine1Based, 1, maxFirst1Based);
        return safeFirst1Based - 1;
    }

    private int resolveLineSpacePx() {
        GetTextLayoutAckParam ack = mLastRemoteTextLayoutAck;
        if (ack == null) return 0;
        return Math.max(0, ack.lineSpacePx);
    }

    private int resolveLineHeightPx(@Nullable TextLayoutResult layout, int windowLines) {
        if (layout != null && layout.lineHeightPx > 0) return layout.lineHeightPx;
        GetTextLayoutAckParam ack = mLastRemoteTextLayoutAck;
        int viewH = ack != null ? ack.totalHeightPx : 0;
        int n = windowLines > 0 ? windowLines : 1;
        if (viewH > 0 && n > 0) return Math.max(1, viewH / n);
        return 1;
    }

    private int resolveViewHeightPx(int windowLines, int lineHeightPx) {
        GetTextLayoutAckParam ack = mLastRemoteTextLayoutAck;
        int viewH = ack != null ? ack.totalHeightPx : 0;
        if (viewH > 0) return viewH;
        int n = windowLines > 0 ? windowLines : 1;
        return Math.max(1, n * Math.max(1, lineHeightPx));
    }

    /**
     * 计算遮罩边界在视口内的 y 坐标（px）。
     * 其中边界表示“从上往下数到第 linesAboveBoundary 行结束处”的位置，会结合行间距做半行修正并夹紧到视口范围。
     *
     * @param linesAboveBoundary 边界上方的行数（例如 1 表示第 1 行结束处；n-1 表示倒数第 1 行开始处的边界）
     * @param windowLines        当前窗口行数 n
     * @param lineHeightPx       单行高度（px）
     * @param viewHeightPx       视口高度（px）
     * @return 视口内边界 y 坐标（px），范围为 [0, viewHeightPx]
     */
    private int resolveMaskBoundaryPx(int linesAboveBoundary, int windowLines, int lineHeightPx, int viewHeightPx) {
        int n = windowLines > 0 ? windowLines : 1;
        int safeLinesAbove = clamp(linesAboveBoundary, 0, n);
        if (safeLinesAbove <= 0) return 0;
        if (safeLinesAbove >= n) return viewHeightPx;
        int halfLineSpacePx = (resolveLineSpacePx() + 1) / 2;
        long raw = (long) safeLinesAbove * (long) Math.max(1, lineHeightPx) - (long) halfLineSpacePx;
        return clamp((int) raw, 0, viewHeightPx);
    }

    /**
     * 手动/自动翻页：首行/末行做预览，正文显示中间行。头/尾页没有预览行时，关闭对应方向遮罩。
     */
    private MaskHeights computeMaskHeightsForManualOrAuto(TextLayoutResult layout, int startLine, int lineCount, int windowLines) {
        int n = windowLines > 0 ? windowLines : 1;
        int totalLines = layout != null && layout.lines != null ? layout.lines.length : 0;
        int lineHeightPx = resolveLineHeightPx(layout, n);
        int viewHeightPx = resolveViewHeightPx(n, lineHeightPx);

        boolean hasPrevPreview = startLine > 0;
        boolean hasNextPreview = (startLine + lineCount) < totalLines;

        int topMask = (hasPrevPreview && n >= 2) ? resolveMaskBoundaryPx(1, n, lineHeightPx, viewHeightPx) : 0;
        int bottomMask = (hasNextPreview && n >= 2) ? resolveMaskBoundaryPx(n - 1, n, lineHeightPx, viewHeightPx) : viewHeightPx;

        topMask = clamp(topMask, 0, viewHeightPx);
        bottomMask = clamp(bottomMask, 0, viewHeightPx);
        if (bottomMask < topMask) bottomMask = topMask;
        return new MaskHeights(topMask, bottomMask);
    }

    private int resolveFollowHighlightLines(int windowLines, int totalLines) {
        int n = windowLines > 0 ? windowLines : 1;
        int total = Math.max(0, totalLines);
        int hl = PrompterProUtils.getFollowHighlightLines();
        if (hl <= 0) hl = 1;
        hl = Math.min(hl, n);
        if (total > 0) {
            hl = Math.min(hl, total);
        }
        return Math.max(1, hl);
    }

    private MaskHeights computeMaskHeightsForFollow(TextLayoutResult layout, int windowLines, int highlightStartIndexInWindow, int highlightLines) {
        int n = windowLines > 0 ? windowLines : 1;
        int lineHeightPx = resolveLineHeightPx(layout, n);
        int viewHeightPx = resolveViewHeightPx(n, lineHeightPx);

        int hl = highlightLines > 0 ? highlightLines : 1;
        hl = Math.min(hl, n);
        if (hl >= n) return new MaskHeights(0, viewHeightPx);

        int maxStart = Math.max(0, n - hl);
        int visibleStart = clamp(highlightStartIndexInWindow, 0, maxStart);
        int visibleEnd = visibleStart + hl;

        int topMask = resolveMaskBoundaryPx(visibleStart, n, lineHeightPx, viewHeightPx);
        int bottomMask = resolveMaskBoundaryPx(visibleEnd, n, lineHeightPx, viewHeightPx);

        topMask = clamp(topMask, 0, viewHeightPx);
        bottomMask = clamp(bottomMask, 0, viewHeightPx);
        if (bottomMask < topMask) bottomMask = topMask;
        return new MaskHeights(topMask, bottomMask);
    }

    private boolean seekToFollowCursorLineInternal(@Nullable String filePath, int cursorLine, TextLayoutResult layout) {
        if (layout == null || layout.lines == null || layout.lines.length == 0) return false;
        int totalLines = layout.lines.length;
        int windowLines = layout.maxVisibleLines > 0 ? layout.maxVisibleLines : 1;
        int highlightLines = resolveFollowHighlightLines(windowLines, totalLines);
        int highlightPosition = PrompterProUtils.getFollowHighlightPosition();
        int historyLines = resolveFollowHistoryLines(windowLines, highlightLines, highlightPosition);

        int safeCursorLine = clamp(cursorLine, 0, Math.max(0, totalLines - 1));
        int maxHighlightStart = Math.max(0, totalLines - highlightLines);
        int highlightStartDocLine = clamp(safeCursorLine, 0, maxHighlightStart);

        int desiredStart = highlightStartDocLine - historyLines;
        int maxStart = Math.max(0, totalLines - windowLines);
        int safeStart = clamp(desiredStart, 0, maxStart);
        int safeLines = Math.min(windowLines, totalLines - safeStart);

        int highlightStartInWindow = clamp(highlightStartDocLine - safeStart, 0, Math.max(0, safeLines - 1));
        highlightStartInWindow = clamp(highlightStartInWindow, 0, Math.max(0, windowLines - highlightLines));

        int[] range = layout.windowUtf8Range(safeStart, safeLines);
        int offset = range != null && range.length > 0 ? range[0] : 0;
        int length = range != null && range.length > 1 ? range[1] : 0;

        MaskHeights masks = computeMaskHeightsForFollow(layout, windowLines, highlightStartInWindow, highlightLines);

        int beforeStart = mSeekStartLine.get();
        int beforeLines = mSeekLineCount.get();
        boolean windowChanged = beforeStart != safeStart || beforeLines != safeLines;

        boolean sameSeek = !windowChanged
                && mLastFollowSeekOffset == offset
                && mLastFollowSeekLength == length
                && mLastFollowSeekTopMaskHeight == masks.topMaskHeight
                && mLastFollowSeekBottomMaskHeight == masks.bottomMaskHeight;
        if (sameSeek) return false;

        seekTo(offset, length, masks.topMaskHeight, masks.bottomMaskHeight, SEEK_DURATION_ANIMATION_MS);
        mLastFollowSeekOffset = offset;
        mLastFollowSeekLength = length;
        mLastFollowSeekTopMaskHeight = masks.topMaskHeight;
        mLastFollowSeekBottomMaskHeight = masks.bottomMaskHeight;

        if (windowChanged) {
            mSeekStartLine.set(safeStart);
            mSeekLineCount.set(safeLines);
            notifySeekChanged(filePath, safeStart, safeLines);
        }
        return true;
    }

    private void reapplyFollowHighlightConfigIfNeeded() {
        mLastFollowSeekOffset = -1;
        mLastFollowSeekLength = -1;
        mLastFollowSeekTopMaskHeight = -1;
        mLastFollowSeekBottomMaskHeight = -1;
        String filePath = mSeekFilePath;
        if (filePath == null || filePath.isEmpty()) return;
        boolean running;
        final int cursorLine;
        synchronized (mFollowLock) {
            running = mFollowRunning;
            cursorLine = mLastFollowCursorLine;
        }
        if (!running) return;
        if (cursorLine < 0) return;
        mWorker.execute(new Runnable() {
            @Override
            public void run() {
                TextLayoutResult layout = ensureSeekLayoutReady(filePath);
                if (layout == null || layout.lines == null || layout.lines.length == 0) return;
                seekToFollowCursorLineInternal(filePath, cursorLine, layout);
            }
        });
    }

    private void resetFollowProgressToDocStartAsync() {
        String filePath = mSeekFilePath;
        if (filePath == null || filePath.isEmpty()) return;
        int desiredCursorLine;
        int stored = mFollowInitialCursorLine;
        String storedPath = mFollowInitialCursorFilePath;
        if (stored >= 0 && TextUtils.equals(filePath, storedPath)) {
            desiredCursorLine = stored;
        } else {
            desiredCursorLine = mSeekStartLine.get();
        }
        final int cursorLineForSeek = desiredCursorLine;
        mWorker.execute(new Runnable() {
            @Override
            public void run() {
                TextLayoutResult layout = ensureSeekLayoutReady(filePath);
                String sourceText = mSeekSourceText;
                if (layout == null || sourceText == null || layout.lines == null || layout.lines.length == 0) return;
                int totalLines = layout.lines.length;
                int safeCursorLine = clamp(cursorLineForSeek, 0, Math.max(0, totalLines - 1));
                int startCharUtf16 = safeLineStartUtf16(layout, safeCursorLine);
                synchronized (mFollowLock) {
                    if (!mFollowRunning) return;
                    mFollowAligner = new FollowAligner(sourceText);
                    mFollowAligner.seekToChar(startCharUtf16);
                    mLastFollowSeekMs = 0L;
                    mLastFollowCursorLine = -1;
                }
                LogUtil.i("prompterFollow resetToDocStart file=" + filePath
                        + " totalLines=" + totalLines
                        + " cursorLine=" + safeCursorLine
                        + " startCharUtf16=" + startCharUtf16
                        + " windowLines=" + layout.maxVisibleLines);
                seekToFollowCursorLineInternal(filePath, safeCursorLine, layout);
            }
        });
    }

    @Nullable
    public TextLayoutAckSnapshot getLastTextLayoutAckSnapshot() {
        GetTextLayoutAckParam ack = mLastRemoteTextLayoutAck;
        if (ack == null) return null;
        TextLayoutAckSnapshot s = new TextLayoutAckSnapshot();
        s.textSizePx = ack.textSizePx;
        s.totalWidthPx = ack.totalWidthPx;
        s.totalHeightPx = ack.totalHeightPx;
        s.paddingHorizontalPx = ack.paddingHorizontalPx;
        s.paddingVerticalPx = ack.paddingVerticalPx;
        s.letterSpacePx = ack.letterSpacePx;
        s.lineSpacePx = ack.lineSpacePx;
        s.breakAll = ack.breakAll;
        return s;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        stopKeepAliveTimer();
        stopTick();
        stopAutoPaging();
        stopFollow();
        DeviceManager.getInstance().requestSetUploadProgressVisible(0, null);
        PrompterExtClient client = mPrompterExtClient;
        mPrompterExtClient = null;
        if (client != null) {
            H6ClientProvider.getInstance().releasePrompterClient(client);
        }
        DeviceManager.getInstance().removeDeviceTouchListener(mDeviceTouchListener);
        DeviceManager.getInstance().removeDeviceStatusListener(mDeviceStatusListener);
        mWorker.shutdownNow();
    }

    public String getRunningDocPath() {
        return mRunningDocPath;
    }

    public boolean isPrompterInProgress() {
        return !TextUtils.isEmpty(getRunningDocPath());
    }

    public boolean isFollowInProgress() {
        if (TextUtils.isEmpty(getRunningDocPath())) return false;
        if (!isPromptTimerRunning()) return false;
        synchronized (mFollowLock) {
            return mFollowRunning;
        }
    }

    public void setRunningDocPath(@Nullable String path) {
        if (path == null) {
            if (mRunningDocPath == null) return;
            mRunningDocPath = null;
            mPromptSessionMode = -1;
            mLastRunningAppliedMode = -1;
            endPromptSession();
            notifyRunningDocChanged(null);
            return;
        }
        if (path.equals(mRunningDocPath)) return;
        mRunningDocPath = path;
        if (mPromptSessionMode == -1) {
            mPromptSessionMode = PrompterProUtils.getMode();
        }
        synchronized (mPromptTimerLock) {
            if (mPromptTimerDocPath == null || !path.equals(mPromptTimerDocPath)) {
                mPromptTimerDocPath = path;
                mPromptTimerElapsedMs = 0L;
                mPromptTimerStartRealtimeMs = SystemClock.elapsedRealtime();
                mPromptTimerRunning = true;
            }
        }
        applyModeForCurrentState();
        notifyRunningDocChanged(path);
    }

    private boolean shouldTickRunNow() {
        if (TextUtils.isEmpty(getRunningDocPath())) return false;
        return isPromptTimerRunning();
    }

    private void startTick() {
        synchronized (mTickLock) {
            if (mTickRunning) return;
            mTickRunning = true;
        }
        mMainHandler.removeCallbacks(mTickRunnable);
        mMainHandler.post(mTickRunnable);
    }

    private void stopTick() {
        synchronized (mTickLock) {
            if (!mTickRunning) return;
            mTickRunning = false;
        }
        mMainHandler.removeCallbacks(mTickRunnable);
    }

    private void sendStateIfNeeded(int state) {
        if (mLastSentState == state) return;
        PrompterExtClient client = getPrompterExtClient();
        if (client != null) {
            client.sendSetState(new SetStatePayload(state), null);
            mLastSentState = state;
        }
    }

    private void sendTickIfNeeded(int tickSec) {
        if (mLastSentTick == tickSec) return;
        PrompterExtClient client = getPrompterExtClient();
        if (client != null) {
            client.sendSetTickUnreliable(new SetTickPayload(tickSec));
            mLastSentTick = tickSec;
        }
    }

    private void notifyUploadRequired(@Nullable String filePath) {
        UploadPromptListener l = mUploadPromptListener;
        if (l == null) return;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                l.onUploadRequired(filePath);
            }
        });
    }

    private void notifySetPrompterFileError(@Nullable String filePath, int code, @Nullable String msg) {
        PrompterFileListener l = mPrompterFileListener;
        if (l == null) return;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                l.onSetPrompterFileError(filePath, code, msg);
            }
        });
    }

    private void notifySetPrompterFileSuccess(@Nullable String filePath) {
        PrompterFileListener l = mPrompterFileListener;
        if (l == null) return;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                l.onSetPrompterFileSuccess(filePath);
            }
        });
    }

    private void uploadFileToDeviceInternal(File file) {
        if (file == null || !file.exists() || !file.isFile()) return;
        String absPath = file.getAbsolutePath();
        LogUtil.i("uploadFile begin file=" + absPath + " remoteDir=" + VN_DIR);
        synchronized (mUploadLock) {
            if (absPath != null && absPath.equals(mUploadingFilePath)) {
                LogUtil.i("uploadFile skip duplicate file=" + absPath);
                return;
            }
            mUploadingFilePath = absPath;
        }
        mWorker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    uploadFileToDeviceByH6Api(file, absPath);
                } catch (Throwable t) {
                    LogUtil.i("uploadFile exception " + t.getMessage());
                    finishUploadWithError(absPath, -1, t.getMessage());
                }
            }
        });
    }

    private void uploadFileToDeviceByH6Api(File file, String absPath) {
        VNFile vnFile = VNUtils.initVNFile(file, VN_DIR);
        if (vnFile == null) {
            throw new IllegalStateException("init h6 upload file failed");
        }
        int pktCount = getUploadPktCount(file);
        if (pktCount <= 0) {
            throw new IllegalArgumentException("upload file is empty");
        }
        uploadH6FilePkt(file, absPath, vnFile, pktCount, 0);
    }

    private void uploadH6FilePkt(File file, String absPath, VNFile vnFile, int pktCount, int pktIndex) {
        int start = UPLOAD_PKT_SIZE * pktIndex;
        int len = (int) Math.min(UPLOAD_PKT_SIZE, file.length() - start);
        byte[] pktData = getUploadPktFromFile(file, start, len);
        if (pktData == null || pktData.length == 0) {
            finishUploadWithError(absPath, -1, "read upload pkt failed");
            return;
        }
        VNFile.PktBean pktBean = buildUploadPktBean(pktCount, pktIndex + 1, pktData);
        vnFile.setPkt(pktBean);
        LogUtil.i("uploadFile progress " + (pktIndex + 1) + "/" + pktCount);
        DeviceManager.getInstance().requestWriteFile(vnFile, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                if (pktIndex == 0) {
                    DeviceManager.getInstance().requestSetUploadProgressVisible(1, null);
                }
            }

            @Override
            public void onSuccess(Void obj) {
                int nextPktIndex = pktIndex + 1;
                if (nextPktIndex < pktCount) {
                    // 记录断点，熄屏中断后可从这里续传。
                    mResumeUploadFile = file;
                    mResumeUploadAbsPath = absPath;
                    mResumeUploadVnFile = vnFile;
                    mResumeUploadPktCount = pktCount;
                    mResumeUploadNextPktIndex = nextPktIndex;
                    uploadH6FilePkt(file, absPath, vnFile, pktCount, nextPktIndex);
                    return;
                }
                finishUploadWithSuccess(file, absPath);
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("uploadFile error i=" + code + " s=" + msg);
                if (code == DeviceManager.LOCAL_ERR_DEVICE_SCREEN_OFF) {
                    // 熄屏中断：保留断点记录，亮屏后续传。
                    finishUploadWithError(absPath, code, msg);
                } else if (mResumeUploadFile != null
                        && absPath.equals(mResumeUploadAbsPath)) {
                    // 断点续传失败（眼镜端不完整文件可能已被清掉），清断点从头传。
                    LogUtil.i("resume upload failed, fallback to full upload file=" + absPath);
                    clearResumeUpload();
                    startPrompterFile(absPath);
                } else {
                    clearResumeUpload();
                    finishUploadWithError(absPath, code, msg);
                }
            }
        });
    }

    private void clearResumeUpload() {
        mResumeUploadFile = null;
        mResumeUploadAbsPath = null;
        mResumeUploadVnFile = null;
        mResumeUploadPktCount = 0;
        mResumeUploadNextPktIndex = 0;
    }

    private void finishUploadWithSuccess(File file, String absPath) {
        LogUtil.i("uploadFile complete file=" + file.getAbsolutePath());
        mPendingRetryAfterScreenOn = null;
        clearResumeUpload();
        DeviceManager.getInstance().requestSetUploadProgressVisible(0, null);
        synchronized (mUploadLock) {
            if (absPath != null && absPath.equals(mUploadingFilePath)) {
                mUploadingFilePath = null;
            }
        }
        clearRemoteCheckAutoUploadAttempts(absPath);
        setPrompterFileInternal(absPath, true);
    }

    private void finishUploadWithError(String absPath, int code, @Nullable String msg) {
        if (code == DeviceManager.LOCAL_ERR_DEVICE_SCREEN_OFF) {
            // 熄屏拦截：hide 指令会被丢弃，登记待补发；
            // remoteCheck 重试计数清掉，下次亮屏重新走完整上传。
            mPendingHideUploadProgress = true;
            mPendingRetryAfterScreenOn = absPath;
            clearRemoteCheckAutoUploadAttempts(absPath);
        } else {
            // 其他错误：不再自动重试，交给用户手动点"继续"。
            mPendingRetryAfterScreenOn = null;
        }
        DeviceManager.getInstance().requestSetUploadProgressVisible(0, null);
        synchronized (mUploadLock) {
            if (absPath != null && absPath.equals(mUploadingFilePath)) {
                mUploadingFilePath = null;
            }
        }
        notifySetPrompterFileError(absPath, code, msg);
    }

    private int getUploadPktCount(File file) {
        long fileSize = file.length();
        int count = (int) (fileSize / UPLOAD_PKT_SIZE);
        if (fileSize % UPLOAD_PKT_SIZE != 0) {
            count++;
        }
        return count;
    }

    private byte[] getUploadPktFromFile(File file, int start, int len) {
        try {
            RandomAccessFile accessFile = new RandomAccessFile(file, "r");
            if (len > accessFile.length() - start) {
                accessFile.close();
                return null;
            }
            byte[] data = new byte[len];
            accessFile.seek(start);
            accessFile.readFully(data);
            accessFile.close();
            return data;
        } catch (FileNotFoundException e) {
            e.printStackTrace();
        } catch (IOException e) {
            e.printStackTrace();
        }
        return null;
    }

    private VNFile.PktBean buildUploadPktBean(int totalPkt, int curPkt, byte[] data) {
        VNFile.PktBean pktBean = new VNFile.PktBean();
        pktBean.setTotal(totalPkt);
        pktBean.setCur(curPkt);
        pktBean.setCrc32((long) ByteUtils.getCRC16CCITT(data));
        pktBean.setRaw(null);
        pktBean.setBytes(data);
        return pktBean;
    }

    public void clearRunningDocPathIfMatch(@Nullable String path) {
        if (path == null) return;
        String cur = mRunningDocPath;
        if (cur == null) return;
        if (cur.equals(path)) {
            mRunningDocPath = null;
            endPromptSession();
            notifyRunningDocChanged(null);
        }
    }

    public void addRunningDocListener(RunningDocListener listener) {
        if (listener == null) return;
        mRunningDocListeners.addIfAbsent(listener);
    }

    public void removeRunningDocListener(RunningDocListener listener) {
        if (listener == null) return;
        mRunningDocListeners.remove(listener);
    }

    public int requestMeasure(String filePath, int fontSizePx, MeasureCallback callback) {
        int requestId = mReqSeq.getAndIncrement();
        mWorker.execute(new Runnable() {
            @Override
            public void run() {
                String source = PrompterProUtils.readUtf8Text(filePath);
                if (source == null) {
                    postError(requestId, filePath, callback);
                    return;
                }
                GetTextLayoutAckParam ack = mLastRemoteTextLayoutAck;
                TextLayoutResult layout = measureTextLayout(source, fontSizePx, ack);
                cacheLastMeasureLayout(filePath, layout);
                logMeasurePageInfo("requestMeasure", filePath, layout);
                String display = buildDisplayText(source, layout);
                int totalLines = layout != null && layout.lines != null ? layout.lines.length : 0;
                int maxVisibleLines = layout != null ? Math.max(0, layout.maxVisibleLines) : 0;
                postSuccess(requestId, filePath, display, totalLines, maxVisibleLines, callback);
            }
        });
        return requestId;
    }

    public int requestMeasureWithDefaultTextLayout(String filePath, int fontSizePx, MeasureCallback callback) {
        int requestId = mReqSeq.getAndIncrement();
        mWorker.execute(new Runnable() {
            @Override
            public void run() {
                String source = PrompterProUtils.readUtf8Text(filePath);
                if (source == null) {
                    postError(requestId, filePath, callback);
                    return;
                }
                TextLayoutResult layout = measureTextLayout(source, fontSizePx, null);
                cacheLastMeasureLayout(filePath, layout);
                logMeasurePageInfo("requestMeasureWithDefaultTextLayout", filePath, layout);
                String display = buildDisplayText(source, layout);
                int totalLines = layout != null && layout.lines != null ? layout.lines.length : 0;
                int maxVisibleLines = layout != null ? Math.max(0, layout.maxVisibleLines) : 0;
                postSuccess(requestId, filePath, display, totalLines, maxVisibleLines, callback);
            }
        });
        return requestId;
    }

    private void cacheLastMeasureLayout(@Nullable String filePath, @Nullable TextLayoutResult layout) {
        if (filePath == null || filePath.isEmpty()) return;
        synchronized (mMeasureLayoutLock) {
            mLastMeasureFilePath = filePath;
            mLastMeasureLayout = layout;
        }
    }

    private void postSuccess(int requestId, String filePath, String displayText, int totalLines, int maxVisibleLines, MeasureCallback callback) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                callback.onMeasured(requestId, filePath, displayText, totalLines, maxVisibleLines);
            }
        });
    }

    private void postError(int requestId, String filePath, MeasureCallback callback) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                callback.onMeasureError(requestId, filePath);
            }
        });
    }

    @Nullable
    private String ensureTextLayoutFontPath() {
        String cached = mTextLayoutFontPath;
        if (cached != null && !cached.isEmpty()) {
            File f = new File(cached);
            if (f.exists() && f.isFile() && f.length() > 0) {
                return cached;
            }
        }

        File target = new File(getFilesDir(), "textlayout_font.ttf");
        try (InputStream input = getAssets().open("font_h6.ttf");
             FileOutputStream output = new FileOutputStream(target, false)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = input.read(buf)) > 0) {
                output.write(buf, 0, n);
            }
            output.flush();
        } catch (IOException e) {
            return null;
        }

        mTextLayoutFontPath = target.getAbsolutePath();
        return mTextLayoutFontPath;
    }

    private TextLayoutResult measureTextLayout(String text, int fontSizePx, @Nullable GetTextLayoutAckParam ack) {
        String fontPath = ensureTextLayoutFontPath();
        if (fontPath == null || fontPath.isEmpty()) return null;

        int letterSpacePx = ack != null ? ack.letterSpacePx : DEFAULT_LETTER_SPACE_PX;
        int lineSpacePx = ack != null ? ack.lineSpacePx : DEFAULT_LINE_SPACE_PX;
        int totalWidthPx = ack != null ? ack.totalWidthPx : DEFAULT_TOTAL_WIDTH_PX;
        int totalHeightPx = ack != null ? ack.totalHeightPx : DEFAULT_TOTAL_HEIGHT_PX;
        int paddingHorizontalPx = ack != null ? ack.paddingHorizontalPx : DEFAULT_PADDING_HORIZONTAL_PX;
        int paddingVerticalPx = ack != null ? ack.paddingVerticalPx : DEFAULT_PADDING_VERTICAL_PX;
        int maxWidthPx = Math.max(0, totalWidthPx - 2 * paddingHorizontalPx);
        int objHeightPx = Math.max(0, totalHeightPx);
        int padTopPx = Math.max(0, paddingVerticalPx);
        int padBottomPx = 0;
        boolean breakAll = ack != null && ack.breakAll;

        LogUtil.i("getTextLayout measureTextLayout fontSizePx=" + fontSizePx
                + " letterSpacePx=" + letterSpacePx
                + " lineSpacePx=" + lineSpacePx
                + " maxWidthPx=" + maxWidthPx
                + " objHeightPx=" + objHeightPx
                + " padTopPx=" + padTopPx
                + " padBottomPx=" + padBottomPx
                + " breakAll=" + breakAll
                + " textLen=" + (text != null ? text.length() : 0));

        TextLayoutResult result = VNTextLayout.measureTextLayout(
                fontPath,
                text,
                fontSizePx,
                letterSpacePx,
                lineSpacePx,
                maxWidthPx,
                objHeightPx,
                padTopPx,
                padBottomPx,
                breakAll);
        if (result == null || result.lines == null || result.lines.length == 0) {
            return null;
        }
        logMeasuredLines("getTextLayout measureTextLayout", text, result);
        return result;
    }

    private static void logMeasuredLines(String tag, @Nullable String sourceText, @Nullable TextLayoutResult result) {
        if (sourceText == null || sourceText.isEmpty()) return;
        if (result == null || result.lines == null || result.lines.length == 0) {
            LogUtil.i(tag + " lines(empty)");
            return;
        }
        int total = result.lines.length;
        LogUtil.i(tag + " lines(total=" + total + ")");
        for (int i = 0; i < total; i++) {
            TextLayoutResult.Line line = result.lines[i];
            if (line == null) {
                LogUtil.i(tag + " line[" + i + "]=null");
                continue;
            }
            int s = clamp(line.startUtf16Index, 0, sourceText.length());
            int e = clamp(line.endUtf16Index, s, sourceText.length());
            String content = sourceText.substring(s, e);
            LogUtil.i(tag + " line[" + i + "] utf16=" + line.startUtf16Index + "-" + line.endUtf16Index + " text=" + content);
        }
    }

    private static void logMeasurePageInfo(String scene, @Nullable String filePath, @Nullable TextLayoutResult result) {
        if (result == null) {
            LogUtil.i(scene + " pageInfo file=" + filePath + " layout=null");
            return;
        }
        int totalLines = result.lines != null ? result.lines.length : 0;
        LogUtil.i(scene + " pageInfo file=" + filePath
                + " totalLines=" + totalLines
                + " maxVisibleLines=" + result.maxVisibleLines
                + " lineHeightPx=" + result.lineHeightPx);
    }

    private static String buildDisplayText(String sourceText, TextLayoutResult result) {
        if (sourceText == null) return "";
        if (result == null || result.lines == null || result.lines.length == 0) return sourceText;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < result.lines.length; i++) {
            TextLayoutResult.Line line = result.lines[i];
            int s = clamp(line.startUtf16Index, 0, sourceText.length());
            int e = clamp(line.endUtf16Index, s, sourceText.length());
            sb.append(sourceText, s, e);
            if (i < result.lines.length - 1) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private void notifyRunningDocChanged(@Nullable String path) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (RunningDocListener l : mRunningDocListeners) {
                    l.onRunningDocChanged(path);
                }
            }
        });
    }

    private void ensurePrompterAppRegistered() {
        PrompterExtClient client = mPrompterExtClient;
        if (client != null && client.isRegistered()) {
            return;
        }
        client = H6ClientProvider.getInstance().getPrompterClient(mPrompterAppCallback);
        if (client != null) {
            mPrompterExtClient = client;
        }
    }

    @Nullable
    private PrompterExtClient getPrompterExtClient() {
        ensurePrompterAppRegistered();
        return mPrompterExtClient;
    }

    private void setFileListMenu() {
        File dir = getExternalFilesDir(PROMPTER_DIR_NAME);
        mFileMenuItemIdToPath.clear();
        ShowFileListMenuPayload menu = new ShowFileListMenuPayload();
        menu.menuId = FILE_LIST_MENU_ID;
        menu.title = getString(R.string.prompter_local_docs_title);
        menu.items = new ArrayList<>();

        File[] files = null;
        if (dir != null && dir.exists()) {
            files = dir.listFiles();
        }
        if (files != null && files.length > 0) {
            Arrays.sort(files, new Comparator<File>() {
                @Override
                public int compare(File o1, File o2) {
                    if (o1 == null && o2 == null) return 0;
                    if (o1 == null) return 1;
                    if (o2 == null) return -1;
                    return Long.compare(o2.lastModified(), o1.lastModified());
                }
            });
        }

        int id = 1;
        if (files != null) {
            for (File f : files) {
                if (f == null || !f.isFile()) continue;
                String name = f.getName();
                if (name == null) continue;
                int itemId = id++;
                menu.items.add(new MenuItemPayload(itemId, name));
                mFileMenuItemIdToPath.put(itemId, f.getAbsolutePath());
            }
        }
        menu.itemCount = menu.items.size();
        menu.defaultItemId = menu.items.isEmpty() ? 0 : menu.items.get(0).id;
        LogUtil.i("setFileListMenu itemCount=" + menu.itemCount
                + " dirExists=" + (dir != null && dir.exists()));
        PrompterExtClient client = getPrompterExtClient();
        if (client != null) {
            client.sendSetFileListMenu(menu, null);
        }
    }

    private void requestGetTextLayout() {
        requestGetTextLayout(null);
    }

    private void requestGetTextLayout(@Nullable TextLayoutParamsCallback cb) {
        requestGetTextLayoutInternal(new TextLayoutRequestCallback() {
            @Override
            public void onSuccess(boolean changed, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after) {
                notifyTextLayoutParams(cb, changed, before, after);
            }

            @Override
            public void onError(int code, @Nullable String msg, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after) {
                notifyTextLayoutParams(cb, false, before, after);
            }
        });
    }

    private void requestGetTextLayoutInternal(@Nullable TextLayoutRequestCallback cb) {
        TextLayoutAckSnapshot before = getLastTextLayoutAckSnapshot();
        PrompterExtClient client = getPrompterExtClient();
        if (client == null) {
            if (mDebugRemeasureAfterGetTextLayoutOnce.getAndSet(false)) {
                LogUtil.i("debugRemeasureAfterGetTextLayout skip(ext client unavailable)");
            }
            if (cb != null) {
                TextLayoutAckSnapshot snapshot = getLastTextLayoutAckSnapshot();
                cb.onError(-1, "prompter ext client unavailable", snapshot, snapshot);
            }
            return;
        }
        client.requestGetTextLayout(new PrompterExtClient.RequestCallback<GetTextLayoutAckParam>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(@Nullable GetTextLayoutAckParam ack) {
                if (ack != null) {
                    TextLayoutAckSnapshot old = applyTextLayoutAck(ack,
                            "getTextLayout ack");
                    if (cb != null) {
                        TextLayoutAckSnapshot now = getLastTextLayoutAckSnapshot();
                        cb.onSuccess(!sameTextLayoutAckSnapshot(old, now), old, now);
                    }
                } else if (cb != null) {
                    cb.onError(-1, "invalid getTextLayout ack", before, before);
                }
            }

            @Override
            public void onError(int code, String msg) {
                if (cb != null) {
                    TextLayoutAckSnapshot snapshot = getLastTextLayoutAckSnapshot();
                    cb.onError(code, msg, before, snapshot);
                }
            }
        });
    }

    private void handleTextLayoutAckPush(GetTextLayoutAckParam ack) {
        if (ack == null) {
            return;
        }
        TextLayoutAckSnapshot old = applyTextLayoutAck(ack, "getTextLayout ack(push)");
        if (mDebugRemeasureAfterGetTextLayoutOnce.getAndSet(false)) {
            debugRemeasureWithAck("getTextLayout ack(push)", ack);
        }
        if (!sameTextLayoutAckSnapshot(old, getLastTextLayoutAckSnapshot())) {
            String filePath = mSeekFilePath;
            if (filePath != null && !filePath.isEmpty()) {
                remeasureSeekLayout(filePath);
            }
        }
    }

    private void handleMenuSelectedPush(OnMenuSelectedPayload sel) {
        if (sel == null) {
            return;
        }
        String picked = mFileMenuItemIdToPath.get(sel.selectedItemId);
        LogUtil.i("onMenuSelected menuId=" + sel.menuId + " selectedItemId=" + sel.selectedItemId + " file=" + picked);
        if (picked == null || picked.isEmpty()) {
            return;
        }
        syncRemoteFontConfigAndRefreshTextLayout(new RemotePrepareCallback() {
            @Override
            public void onPrepared(boolean changed, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after) {
                mWorker.execute(new Runnable() {
                    @Override
                    public void run() {
                        String source = PrompterProUtils.readUtf8Text(picked);
                        GetTextLayoutAckParam ack = mLastRemoteTextLayoutAck;
                        int fontSizePx = (ack != null && ack.textSizePx > 0) ? ack.textSizePx : FONT_SIZE_MEDIUM_PX;
                        TextLayoutResult layout = source != null ? measureTextLayout(source, fontSizePx, ack) : null;
                        LogUtil.i("onMenuSelected measure file=" + picked
                                + " fontSizePx=" + fontSizePx
                                + " sourceLen=" + (source != null ? source.length() : 0)
                                + " lines=" + (layout != null && layout.lines != null ? layout.lines.length : -1)
                                + " maxVisibleLines=" + (layout != null ? layout.maxVisibleLines : -1));

                        if (source != null) {
                            mSeekFilePath = picked;
                            mSeekSourceText = source;
                            mSeekMeasuredLayout = layout;
                            mSeekStartLine.set(0);
                        }

                        startPrompterFile(picked);
                    }
                });
            }

            @Override
            public void onError(int code, @Nullable String msg) {
                UserPromptHelper.showGenericFailure(
                        getApplicationContext(),
                        "prompter.menu.remotePrepare",
                        code,
                        msg,
                        R.string.tips_remote_config_sync_failed
                );
            }
        });
    }

    private TextLayoutAckSnapshot applyTextLayoutAck(GetTextLayoutAckParam ack, String logPrefix) {
        TextLayoutAckSnapshot old = getLastTextLayoutAckSnapshot();
        mLastRemoteTextLayoutAck = ack;
        persistLastTextLayoutAck(ack);
        LogUtil.i(logPrefix
                + " textSizePx=" + ack.textSizePx
                + " totalWidthPx=" + ack.totalWidthPx
                + " totalHeightPx=" + ack.totalHeightPx
                + " paddingHorizontalPx=" + ack.paddingHorizontalPx
                + " paddingVerticalPx=" + ack.paddingVerticalPx
                + " letterSpacePx=" + ack.letterSpacePx
                + " lineSpacePx=" + ack.lineSpacePx
                + " breakAll=" + ack.breakAll);
        return old;
    }

    private void debugRemeasureWithAck(String reason, @Nullable GetTextLayoutAckParam ack) {
        if (ack == null) {
            LogUtil.i("debugRemeasureAfterGetTextLayout skip(ack=null) reason=" + reason);
            return;
        }
        String filePath = mSeekFilePath;
        String text = mSeekSourceText;
        if (text == null && filePath != null && !filePath.isEmpty()) {
            text = PrompterProUtils.readUtf8Text(filePath);
        }
        int fontSizePx = ack.textSizePx > 0 ? ack.textSizePx : FONT_SIZE_MEDIUM_PX;
        TextLayoutResult result = text != null ? measureTextLayout(text, fontSizePx, ack) : null;

        int lineCount = result != null && result.lines != null ? result.lines.length : -1;
        int maxVisibleLines = result != null ? result.maxVisibleLines : -1;
        String firstLine = "";
        String lastLine = "";
        if (result != null && result.lines != null && result.lines.length > 0) {
            TextLayoutResult.Line first = result.lines[0];
            TextLayoutResult.Line last = result.lines[result.lines.length - 1];
            if (first != null) {
                firstLine = first.startUtf16Index + "-" + first.endUtf16Index;
            }
            if (last != null) {
                lastLine = last.startUtf16Index + "-" + last.endUtf16Index;
            }
        }

        LogUtil.i("debugRemeasureAfterGetTextLayout result reason=" + reason
                + " file=" + filePath
                + " fontSizePx=" + fontSizePx
                + " textLen=" + (text != null ? text.length() : 0)
                + " lines=" + lineCount
                + " maxVisibleLines=" + maxVisibleLines
                + " firstUtf16=" + firstLine
                + " lastUtf16=" + lastLine);
    }

    private void restoreLastTextLayoutAck() {
        try {
            String json = MmkvUtil.decodeString(MMKV_KEY_TEXT_LAYOUT_ACK, "");
            if (json == null || json.isEmpty()) return;
            GetTextLayoutAckParam ack = mGson.fromJson(json, GetTextLayoutAckParam.class);
            if (ack != null) {
                mLastRemoteTextLayoutAck = ack;
            }
        } catch (Throwable ignored) {
        }
    }

    private void ensureDefaultTextLayoutAck() {
        if (mLastRemoteTextLayoutAck != null) return;
        GetTextLayoutAckParam ack = new GetTextLayoutAckParam();
        ack.textSizePx = DEFAULT_TEXT_SIZE_PX;
        ack.totalWidthPx = DEFAULT_TOTAL_WIDTH_PX;
        ack.totalHeightPx = DEFAULT_TOTAL_HEIGHT_PX;
        ack.paddingHorizontalPx = DEFAULT_PADDING_HORIZONTAL_PX;
        ack.paddingVerticalPx = DEFAULT_PADDING_VERTICAL_PX;
        ack.letterSpacePx = DEFAULT_LETTER_SPACE_PX;
        ack.lineSpacePx = DEFAULT_LINE_SPACE_PX;
        ack.breakAll = false;
        mLastRemoteTextLayoutAck = ack;
        persistLastTextLayoutAck(ack);
    }

    private void notifyTextLayoutParams(@Nullable TextLayoutParamsCallback cb, boolean changed, @Nullable TextLayoutAckSnapshot before, @Nullable TextLayoutAckSnapshot after) {
        if (cb == null) return;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onTextLayoutParamsUpdated(changed, before, after);
            }
        });
    }

    private static boolean sameTextLayoutAckSnapshot(@Nullable TextLayoutAckSnapshot a, @Nullable TextLayoutAckSnapshot b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.textSizePx == b.textSizePx
                && a.totalWidthPx == b.totalWidthPx
                && a.totalHeightPx == b.totalHeightPx
                && a.paddingHorizontalPx == b.paddingHorizontalPx
                && a.paddingVerticalPx == b.paddingVerticalPx
                && a.letterSpacePx == b.letterSpacePx
                && a.lineSpacePx == b.lineSpacePx
                && a.breakAll == b.breakAll;
    }

    private void persistLastTextLayoutAck(GetTextLayoutAckParam ack) {
        if (ack == null) return;
        try {
            MmkvUtil.encode(MMKV_KEY_TEXT_LAYOUT_ACK, mGson.toJson(ack));
        } catch (Throwable ignored) {
        }
    }

    private boolean shouldAutoPagingRunNow() {
        if (PrompterProUtils.getMode() != MODE_AUTO) return false;
        if (TextUtils.isEmpty(getRunningDocPath())) return false;
        return isPromptTimerRunning();
    }

    private void startAutoPaging() {
        synchronized (mAutoPagingLock) {
            if (mAutoPagingRunning) return;
            mAutoPagingRunning = true;
        }
        mMainHandler.removeCallbacks(mAutoPagingRunnable);
        mMainHandler.postDelayed(mAutoPagingRunnable, AUTO_SCROLL_TICK_MS);
    }

    private void stopAutoPaging() {
        synchronized (mAutoPagingLock) {
            if (!mAutoPagingRunning) return;
            mAutoPagingRunning = false;
        }
        mMainHandler.removeCallbacks(mAutoPagingRunnable);
    }

    /**
     * 匀速提词：Rokid 式匀速平滑上滚。
     * 始终用"整行对齐"的窗口定位，每次向上滚动一行，
     * 动画时长 = 这一行的字数 ÷ 字/分钟，逐行链式播放，视觉上即文字匀速向上移动。
     * @return 距下一步应等待的毫秒数；返回 0 表示已到文末、应停止。
     */
    private long performAutoScrollStep(String filePath) {
        TextLayoutResult layout = ensureSeekLayoutReady(filePath);
        String sourceText = mSeekSourceText;
        if (layout == null || sourceText == null || layout.lines == null || layout.lines.length == 0) {
            return 0;
        }
        int totalLines = layout.lines.length;

        // 首次 ：锚定到当前 seek 所在行
        if (!TextUtils.equals(mAutoScrollSource, sourceText) || mAutoScrollLine < 0) {
            mAutoScrollSource = sourceText;
            mAutoScrollLine = clamp(mSeekStartLine.get(), 0, totalLines - 1);
        }

        int topLine = mAutoScrollLine;
        if (topLine >= totalLines - 1) {
            // 已到最后一行，定位到末屏后停止
            seekAutoWindowAtLine(filePath, layout, totalLines - 1, (int) AUTO_SCROLL_TICK_MS);
            return 0;
        }

        int nextLine = topLine + 1;
        // 向上滚一行所"翻过"的字数 = 移出视口的这一行的字数
        int lineChars = layout.lines[topLine].endUtf16Index - layout.lines[topLine].startUtf16Index;
        if (lineChars < 1) lineChars = 1;
        int charsPerMin = Math.max(1, PrompterProUtils.getAutoCharsPerMinute());
        long duration = Math.round(lineChars * 60000.0 / charsPerMin);
        duration = clamp((int) duration, 300, 15000);

        seekAutoWindowAtLine(filePath, layout, nextLine, (int) duration);
        mAutoScrollLine = nextLine;
        return duration;
    }

    /** 把滚动窗口定位到以 topLine 开头的整行对齐位置，并通知手机端预览同步。 */
    private void seekAutoWindowAtLine(String filePath, TextLayoutResult layout, int topLine, int durationMs) {
        int totalLines = layout.lines.length;
        int windowLines = layout.maxVisibleLines > 0 ? layout.maxVisibleLines : 1;
        int safeTop = clamp(topLine, 0, totalLines - 1);
        int bottomLine = Math.min(totalLines - 1, safeTop + windowLines);
        int count = bottomLine - safeTop + 1;

        int[] range = layout.windowUtf8Range(safeTop, count);
        int offset = range.length > 0 ? range[0] : 0;
        int length = range.length > 1 ? range[1] : 0;

        MaskHeights masks = computeMaskHeightsForManualOrAuto(layout, safeTop, count, windowLines);
        seekTo(offset, length, masks.topMaskHeight, masks.bottomMaskHeight, durationMs);

        mSeekStartLine.set(safeTop);
        mSeekLineCount.set(count);
        notifySeekChanged(filePath, safeTop, count);
    }

    private SpeechSessionSpec buildFollowSpeechSessionSpec() {
        String sourceLanguageId = FOLLOW_SOURCE_LANGUAGE_ID;
        SpeechConfigFacade.getInstance(this).saveSelection(FOLLOW_PROCESSOR_ID, sourceLanguageId, null);
        TwinCaptureSpec captureSpec = new TwinCaptureSpec(
                VNTwin.AUDIO_MODE_CONFERENCE,
                VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_A,
                VNTwin.AUDIO_UPLOAD_SOURCE_NONE,
                0
        );
        return SpeechSessionSpec.builder(FOLLOW_SCENE_ID, captureSpec)
                .addProcessNode(new AudioToTextNodeSpec(
                        FOLLOW_NODE_ID,
                        FOLLOW_CHANNEL_ID,
                        null,
                        AudioToTextEngineType.AZURE,
                        AudioToTextTaskType.TRANSCRIBE,
                        sourceLanguageId,
                        null
                ))
                .build();
    }

    private void startFollow() {
        if (!UserPromptHelper.ensureNetworkAvailable(getApplicationContext(), "prompter.follow.start")) {
            updateFollowState(FOLLOW_STATE_ERROR, getString(R.string.tips_follow_service_failed));
            return;
        }
        synchronized (mFollowLock) {
            if (mFollowRunning) return;
            mFollowRunning = true;
            mLastFollowSeekMs = 0L;
            mLastFollowCursorLine = -1;
        }
        try {
            updateFollowState(FOLLOW_STATE_STARTING, null);
            LogUtil.i("prompterFollow start file=" + mSeekFilePath
                    + " mode=conference engine=azure channel=" + FOLLOW_CHANNEL_ID
                    + " sourceLanguageId=" + FOLLOW_SOURCE_LANGUAGE_ID
                    + " azureRecognitionLanguage=zh-CN");
            closeFollowSpeechSessionQuietly();
            mFollowSpeechSession = Speech.service(this).openSession(buildFollowSpeechSessionSpec(), mFollowSpeechCallback);
        } catch (Throwable ignored) {
            synchronized (mFollowLock) {
                mFollowRunning = false;
                mFollowAligner = null;
                mLastFollowSeekMs = 0L;
                mLastFollowCursorLine = -1;
            }
            updateFollowState(FOLLOW_STATE_ERROR, getString(R.string.tips_follow_service_failed));
            LogUtil.e("prompterFollow start failed file=" + mSeekFilePath + " message=" + ignored.getMessage());
        }
    }

    private void prepareFollowResetToDocStart() {
        String filePath = mSeekFilePath;
        if (filePath == null || filePath.isEmpty()) return;
        int desiredLine;
        int stored = mFollowInitialCursorLine;
        String storedPath = mFollowInitialCursorFilePath;
        if (stored >= 0 && TextUtils.equals(filePath, storedPath)) {
            desiredLine = stored;
        } else {
            int pending = peekPendingStartLine(filePath);
            desiredLine = Math.max(0, pending);
            if (pending > 0) {
                consumePendingStartLine(filePath);
            }
        }
        int currentSeekStart = mSeekStartLine.get();
        int desiredSeekStart = desiredLine > 0 ? desiredLine : currentSeekStart;
        mSeekStartLine.set(desiredSeekStart > 0 ? desiredSeekStart : 0);
        mSeekLineCount.set(0);
        synchronized (mFollowLock) {
            mFollowAligner = null;
            mLastFollowSeekMs = 0L;
            mLastFollowCursorLine = -1;
        }
        mLastFollowSeekOffset = -1;
        mLastFollowSeekLength = -1;
        mLastFollowSeekTopMaskHeight = -1;
        mLastFollowSeekBottomMaskHeight = -1;
        clearFollowHighlight(filePath);
    }

    private void stopFollow() {
        synchronized (mFollowLock) {
            if (!mFollowRunning) return;
            mFollowRunning = false;
            mFollowAligner = null;
            mLastFollowSeekMs = 0L;
            mLastFollowCursorLine = -1;
        }
        LogUtil.i("prompterFollow stop file=" + mSeekFilePath);
        clearFollowHighlight(mSeekFilePath);
        closeFollowSpeechSessionQuietly();
    }

    private void closeFollowSpeechSessionQuietly() {
        SpeechSession session = mFollowSpeechSession;
        mFollowSpeechSession = null;
        if (session == null) return;
        try {
            session.close();
        } catch (Throwable ignored) {
            LogUtil.e("prompterFollow closeSession failed message=" + ignored.getMessage());
        }
    }

    private void applyModeForCurrentState() {
        int mode = mPromptSessionMode != -1 ? mPromptSessionMode : PrompterProUtils.getMode();
        boolean hasRunningDoc = !TextUtils.isEmpty(getRunningDocPath());
        boolean timerRunning = isPromptTimerRunning();
        boolean running = hasRunningDoc && timerRunning;
        int prevRunningMode = mLastRunningAppliedMode;
        if (running) {
            mLastRunningAppliedMode = mode;
        }
        int tickSec = (int) Math.max(0L, getPromptElapsedMs() / 1000L);
        sendTickIfNeeded(tickSec);
        sendStateIfNeeded(running ? PROMPTER_STATE_RUNNING : PROMPTER_STATE_PAUSE);
        if (running) {
            startTick();
        } else {
            stopTick();
        }
        if (!running) {
            if (hasRunningDoc && mode == MODE_FOLLOW) {
                updateFollowState(FOLLOW_STATE_PAUSED, null);
            } else {
                updateFollowState(FOLLOW_STATE_IDLE, null);
            }
            stopAutoPaging();
            stopFollow();
            clearFollowHighlight(mSeekFilePath);
            return;
        }
        if (isFollowInProgress() && mode != MODE_FOLLOW && !isRuntimeConfigChangeInProgress()) {
            PrompterProUtils.setMode(MODE_FOLLOW);
            stopAutoPaging();
            startFollow();
            return;
        }
        if (mode == MODE_AUTO) {
            updateFollowState(FOLLOW_STATE_IDLE, null);
            stopFollow();
            clearFollowHighlight(mSeekFilePath);
            startAutoPaging();
            return;
        }
        if (mode == MODE_FOLLOW) {
            stopAutoPaging();
            boolean enterFollow = prevRunningMode != MODE_FOLLOW;
            long elapsedMs = getPromptElapsedMs();
            int lastCursorLine;
            synchronized (mFollowLock) {
                lastCursorLine = mLastFollowCursorLine;
            }
            boolean justStarted = elapsedMs >= 0L && elapsedMs < 1500L && lastCursorLine < 0;
            boolean needReset = (enterFollow || justStarted) && !mFollowSessionResetDone;
            if (needReset) {
                prepareFollowResetToDocStart();
            }
            startFollow();
            if (needReset) {
                mFollowSessionResetDone = true;
                resetFollowProgressToDocStartAsync();
            }
            return;
        }
        updateFollowState(FOLLOW_STATE_IDLE, null);
        stopAutoPaging();
        stopFollow();
        clearFollowHighlight(mSeekFilePath);
    }

    private void handleFollowSegment(String filePath, @Nullable String segment, boolean isFinal) {
        if (PrompterProUtils.getMode() != MODE_FOLLOW) return;
        if (TextUtils.isEmpty(getRunningDocPath())) return;
        if (!isPromptTimerRunning()) return;
        if (segment == null || segment.isEmpty()) return;
        if (filePath == null || filePath.isEmpty()) return;
        if (!filePath.equals(mSeekFilePath)) return;
        synchronized (mFollowLock) {
            if (!mFollowRunning) return;
        }

        TextLayoutResult layout = ensureSeekLayoutReady(filePath);
        String sourceText = mSeekSourceText;
        if (layout == null || sourceText == null || layout.lines == null || layout.lines.length == 0) return;

        FollowAligner aligner;
        synchronized (mFollowLock) {
            if (mFollowAligner == null) {
                mFollowAligner = new FollowAligner(sourceText);
                int seekLine = mSeekStartLine.get();
                int startChar = safeLineStartUtf16(layout, seekLine);
                mFollowAligner.seekToChar(startChar);
            }
            aligner = mFollowAligner;
        }

        FollowAligner.FollowResult res = aligner.update(segment, isFinal);
        if (res == null) return;

        int probeChar = res.charEnd > 0 ? (res.charEnd - 1) : res.charStart;
        if (probeChar < 0) probeChar = 0;
        int cursorLine = findLineForChar(layout, probeChar);
        if (cursorLine < 0) return;

        updateFollowHighlightIfNeeded(filePath, res, isFinal, layout);

        long now = SystemClock.elapsedRealtime();
        synchronized (mFollowLock) {
            if (mLastFollowCursorLine >= 0 && cursorLine < (mLastFollowCursorLine - 2)) return;
            if (now - mLastFollowSeekMs < FOLLOW_SEEK_THROTTLE_MS) return;
        }
        boolean sent = seekToFollowCursorLineInternal(filePath, cursorLine, layout);
        synchronized (mFollowLock) {
            if (sent) {
                mLastFollowSeekMs = now;
            }
            mLastFollowCursorLine = cursorLine;
        }
    }

    private void clearFollowHighlight(@Nullable String filePath) {
        mLastFollowHighlightMs = 0L;
        mLastFollowHighlightStart = -1;
        mLastFollowHighlightEnd = -1;
        notifyFollowHighlightChanged(filePath, -1, -1);
    }

    private void updateFollowHighlightIfNeeded(@Nullable String filePath, FollowAligner.FollowResult res, boolean isFinal, @Nullable TextLayoutResult fallbackLayout) {
        if (filePath == null || filePath.isEmpty()) return;
        if (res == null) return;
        int s = Math.max(0, res.charStart);
        int e = Math.max(s, res.charEnd);
        if (s >= e) return;

        long now = SystemClock.elapsedRealtime();
        if (!isFinal) {
            if (now - mLastFollowHighlightMs < 120L) return;
            int segLen = e - s;
            double minScore = (segLen < 6 ? 0.88 : (segLen >= 10 ? 0.55 : 0.80));
            if (res.score < minScore) return;
        }

        TextLayoutResult layout = resolveHighlightLayout(filePath, fallbackLayout);
        int[] displayRange = mapUtf16RangeToDisplayRange(layout, s, e);
        if (displayRange == null || displayRange.length < 2) return;

        int ds = Math.max(0, displayRange[0]);
        int de = Math.max(ds, displayRange[1]);
        if (ds >= de) return;
        if (!isFinal) {
            if (mLastFollowHighlightStart >= 0 && ds < (mLastFollowHighlightStart - 5)) return;
            int segLen = e - s;
            if (segLen < 6 && mLastFollowHighlightStart >= 0 && (ds - mLastFollowHighlightStart) > 120) return;
        }
        if (mLastFollowHighlightStart == ds && mLastFollowHighlightEnd == de) return;

        mLastFollowHighlightMs = now;
        mLastFollowHighlightStart = ds;
        mLastFollowHighlightEnd = de;
        notifyFollowHighlightChanged(filePath, ds, de);
    }

    private TextLayoutResult resolveHighlightLayout(String filePath, @Nullable TextLayoutResult fallbackLayout) {
        synchronized (mMeasureLayoutLock) {
            if (filePath.equals(mLastMeasureFilePath) && mLastMeasureLayout != null && mLastMeasureLayout.lines != null && mLastMeasureLayout.lines.length > 0) {
                return mLastMeasureLayout;
            }
        }
        return fallbackLayout;
    }

    private static int[] mapUtf16RangeToDisplayRange(@Nullable TextLayoutResult layout, int srcStart, int srcEnd) {
        if (layout == null || layout.lines == null || layout.lines.length == 0) return null;
        int start = Math.max(0, srcStart);
        int end = Math.max(start, srcEnd);
        int displayPos = 0;
        Integer outStart = null;
        Integer outEnd = null;
        for (int i = 0; i < layout.lines.length; i++) {
            TextLayoutResult.Line line = layout.lines[i];
            int s = line != null ? Math.max(0, line.startUtf16Index) : 0;
            int e = line != null ? Math.max(s, line.endUtf16Index) : s;
            int lineLen = Math.max(0, e - s);
            int lineDisplayStart = displayPos;
            int lineDisplayEnd = displayPos + lineLen;

            if (outStart == null && start >= s && start <= e) {
                outStart = lineDisplayStart + Math.min(lineLen, Math.max(0, start - s));
            }
            if (end >= s && end <= e) {
                outEnd = lineDisplayStart + Math.min(lineLen, Math.max(0, end - s));
                break;
            }
            if (outStart != null && end > e) {
                outEnd = lineDisplayEnd;
            }

            displayPos = lineDisplayEnd + 1;
        }
        if (outStart == null || outEnd == null) return null;
        return new int[]{outStart, outEnd};
    }

    private static int safeLineStartUtf16(TextLayoutResult layout, int lineIndex) {
        if (layout == null || layout.lines == null || layout.lines.length == 0) return 0;
        int idx = Math.max(0, Math.min(lineIndex, layout.lines.length - 1));
        TextLayoutResult.Line line = layout.lines[idx];
        return line != null ? Math.max(0, line.startUtf16Index) : 0;
    }

    private static int findLineForChar(TextLayoutResult layout, int charIndex) {
        if (layout == null || layout.lines == null || layout.lines.length == 0) return -1;
        int lo = 0;
        int hi = layout.lines.length - 1;
        int target = Math.max(0, charIndex);
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            TextLayoutResult.Line line = layout.lines[mid];
            int s = line != null ? line.startUtf16Index : 0;
            int e = line != null ? line.endUtf16Index : s;
            if (target < s) {
                hi = mid - 1;
            } else if (target >= e) {
                lo = mid + 1;
            } else {
                return mid;
            }
        }
        int idx = Math.max(0, Math.min(lo, layout.lines.length - 1));
        return idx;
    }

    private static class FollowAligner {
        private final String originalText;
        private final String normalizedText;
        private int docPtr = 0;

        private final int backWindow;
        private final int fwdWindow;
        private final int maxJumpChars = 60;
        private final double midThreshold = 0.82;
        private final double finalThreshold = 0.90;
        private final int tailPad = 2;
        private int stableCount = 0;
        private final int needStable = 2;

        FollowAligner(String text) {
            this.originalText = text;
            this.backWindow = PrompterProUtils.getFollowBackWindowValue();
            this.fwdWindow = PrompterProUtils.getFollowFwdWindowValue();
            this.normalizedText = normalize(text);
        }

        String textSnapshot() {
            return originalText;
        }

        int getDocPtr() {
            return docPtr;
        }

        void seekToChar(int pos) {
            if (pos < 0) pos = 0;
            if (pos > originalText.length()) pos = originalText.length();
            this.docPtr = pos;
            stableCount = 0;
        }

        FollowResult update(String segment, boolean isFinal) {
            String segNorm = normalize(segment);
            if (segNorm.isEmpty()) return null;

            int len = segNorm.length();
            if (len <= 2) return null;
            int focusLen = len;
            if (len >= 10) {
                focusLen = Math.min(12, len);
            }
            String segFocus = (focusLen == len) ? segNorm : segNorm.substring(len - focusLen);

            int nLen = normalizedText.length();
            int bw = (len < 6 ? Math.min(backWindow, 60) : backWindow);
            int fw = (len < 6 ? Math.min(fwdWindow, 160) : fwdWindow);
            int start = Math.max(0, docPtr - bw);
            int end = Math.min(nLen, docPtr + fw);
            String window = normalizedText.substring(start, end);

            int idxInWindow = window.indexOf(segFocus);
            int bestPos;
            double score;

            if (idxInWindow >= 0) {
                bestPos = start + idxInWindow;
                score = 1.0;
            } else {
                int docPtrRel = Math.max(0, docPtr - start);
                Match m = fuzzyBest(window, segFocus, docPtrRel);
                bestPos = (m.pos >= 0) ? (start + m.pos) : -1;
                score = m.score;
            }

            if (bestPos < 0) {
                stableCount = 0;
                return null;
            }

            int charStart = bestPos;
            int charEnd = Math.min(bestPos + segFocus.length(), nLen);
            double midT = (len < 6 ? Math.max(0.88, midThreshold) : (len >= 10 ? 0.55 : midThreshold));
            double finalT = (len < 6 ? Math.max(0.93, finalThreshold) : (len >= 10 ? 0.55 : finalThreshold));
            int maxJump = maxJumpChars;
            int tail = tailPad;
            int needStb = (len < 6 ? 2 : needStable);

            if (!isFinal) {
                if (score < midT) {
                    stableCount = 0;
                    return null;
                }
                stableCount++;
                if (stableCount >= needStb) {
                    int target = Math.max(docPtr, charEnd - tail);
                    docPtr = Math.min(target, docPtr + maxJump);
                    stableCount = 0;
                }
            } else {
                if (score < finalT) {
                    stableCount = 0;
                    return null;
                }
                docPtr = charEnd;
                stableCount = 0;
            }

            return new FollowResult(charStart, charEnd, score);
        }

        private static String normalize(String s) {
            StringBuilder sb = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c >= 'A' && c <= 'Z') {
                    sb.append((char) (c + 32));
                } else if (c == '\r') {
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private static class Match {
            int pos;
            double score;

            Match(int p, double s) {
                pos = p;
                score = s;
            }
        }

        /** 近邻范围（字符数，≈5 个汉字）。候选位置与当前进度（docPtr）距离在此范围内 → 完全不扣分。 */
        private static final int ALIGN_NEAR_RANGE_CHARS = 15;
        /** 距离扣分的上限（25%）。候选位置再远，最多也只扣 1/4 的原始分（保留 75% 以上），防止远方真匹配被误伤。 */
        private static final double ALIGN_FAR_PENALTY_MAX_RATIO = 0.25;
        /** 超过近邻范围后，再走出多少字符达到「扣一半满额」（控制衰减曲线的陡缓）。
         *  默认 120：= 近邻+120=135 字符时扣 12.5%，= 近邻+240=255 字符时扣满 25%。 */
        private static final int ALIGN_FAR_PENALTY_HALF_DIST = 120;

        /**
         * 对「离当前进度越远的候选匹配」按距离线性减分，越远分越低。
         *
         * @param rawScore  原始匹配度（0~1），就是逐字符对出来的分数，还没打任何折。
         * @param relPos    候选位置在「当前搜索切片（hay）」里的偏移下标（从 0 开始数）。
         * @param docPtrRel 当前进度（docPtr）也换算成「同一搜索切片里的偏移下标」，方便直接算距离。
         * @return 距离偏移减分后的最终得分。
         */
        private static double decayMatchScoreByDistance(double rawScore, int relPos, int docPtrRel) {
            int dist = Math.abs(relPos - docPtrRel);
            if (dist <= ALIGN_NEAR_RANGE_CHARS) return rawScore;
            int exceed = dist - ALIGN_NEAR_RANGE_CHARS;
            double ratio = exceed / (ALIGN_FAR_PENALTY_HALF_DIST * 1.0);
            if (ratio > 1.0) ratio = 1.0;
            double penalty = ALIGN_FAR_PENALTY_MAX_RATIO * ratio;
            return rawScore * (1.0 - penalty);
        }

        /**
         * 用语音识别后的文本（needle），在当前搜索切片（hay）里找出「对得上字最多」且「离当前进度最近」的起始位置。
         *
         * @param hay       当前这一轮要搜的文本切片（≈ 向后窗口+向前窗口之和那么长）。
         * @param needle    语音识别这一轮「末尾几个字」（因为末尾才是"正在念"的，长句只看尾巴）。
         * @param docPtrRel 当前进度换算成 hay 里的偏移下标，传给打折函数用。
         * @return Match{pos: 最佳命中在 hay 里的起始下标（-1=没找到）, score: 打折后的最终分}。
         */
        private static Match fuzzyBest(String hay, String needle, int docPtrRel) {
            int hLen = hay.length();
            int nLen = needle.length();
            int bestPos = -1;
            double bestScore = 0.0;
            if (nLen == 0) return new Match(-1, 0.0);
            for (int i = 0; i + nLen <= hLen; i++) {
                int match = 0;
                for (int j = 0; j < nLen; j++) {
                    char hc = hay.charAt(i + j);
                    char nc = needle.charAt(j);
                    if (hc == nc) {
                        match++;
                    } else if (isWeakDiff(hc, nc)) {
                        match += 0.5;
                    }
                }
                double rawScore = match / (double) nLen;
                double score = decayMatchScoreByDistance(rawScore, i, docPtrRel);
                if (score > bestScore) {
                    bestScore = score;
                    bestPos = i;
                }
            }
            return new Match(bestPos, bestScore);
        }

        private static boolean isWeakDiff(char a, char b) {
            if (Character.isWhitespace(a) && Character.isWhitespace(b)) return true;
            String punct = ",.;:!?，。！？；：、";
            return punct.indexOf(a) >= 0 && punct.indexOf(b) >= 0;
        }

        static class FollowResult {
            final int charStart;
            final int charEnd;
            final double score;

            FollowResult(int s, int e, double sc) {
                charStart = s;
                charEnd = e;
                score = sc;
            }
        }
    }

    public static class TextLayoutAckSnapshot {
        public int textSizePx;
        public int totalWidthPx;
        public int totalHeightPx;
        public int paddingHorizontalPx;
        public int paddingVerticalPx;
        public int letterSpacePx;
        public int lineSpacePx;
        public boolean breakAll;
    }

}
