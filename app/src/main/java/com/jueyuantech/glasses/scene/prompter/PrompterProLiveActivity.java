package com.jueyuantech.glasses.scene.prompter;

import android.content.ComponentName;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.UnderlineSpan;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.RemoteViewCoordinator;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.io.File;
import java.util.Locale;

public class PrompterProLiveActivity extends AppCompatActivity implements View.OnClickListener {

    private static boolean sLiveActivityForeground = false;

    public static boolean isLiveActivityForeground() {
        return sLiveActivityForeground;
    }

    private static final String EXTRA_FILE_PATH = "extra_file_path";
    private static final String EXTRA_AUTO_START = "extra_auto_start";
    private static final String EXTRA_START_LINE = "extra_start_line";
    private static final String TIME_HMS_FORMAT = "%02d:%02d:%02d";

    private ImageView mBackIv;
    private ImageView mSettingsIv;
    private TextView mTimerTv;
    private TextView mFollowStatusTv;
    private View mFollowStatusContainer;
    private View mFollowStatusDot;
    private TextView mContentTv;
    private ScrollView mContentSv;
    private View mGestureOverlay;
    private Button mToggleBtn;
    private Button mEndBtn;

    private float mSwipeStartY = 0f;
    private float mSwipeTriggerDistancePx = 0f;
    private boolean mSwipeTriggeredThisGesture = false;

    private final Handler mUiHandler = new Handler();
    private final Runnable mTimerRunnable = new Runnable() {
        @Override
        public void run() {
            PrompterProService service = mService;
            if (service == null || !mServiceBound) return;
            if (mTimerTv != null) {
                mTimerTv.setText(formatElapsed(service.getPromptElapsedMs()));
            }
            if (service.isPromptTimerRunning()) {
                mUiHandler.postDelayed(this, 200);
            }
        }
    };

    private File mFile;
    private int mFontLevel = 1;
    private boolean mAutoStart;
    private boolean mAutoStartHandled;
    private int mPendingStartLine = 0;

    private PrompterProService mService;
    private boolean mServiceBound;
    private int mLastMeasureReqId = 0;
    private String mDisplayText;
    private int[] mDisplayLineStartOffsets;
    private int mHighlightStartLine = -1;
    private int mHighlightLineCount = 0;
    private int mFollowHighlightStartOffset = -1;
    private int mFollowHighlightEndOffset = -1;
    private int mFollowState = PrompterProService.FOLLOW_STATE_IDLE;
    @Nullable
    private String mFollowStateDetail;
    private boolean mSwipeEnabled = false;
    private boolean mStartingInProgress = false;
    private boolean mPendingStartAfterSetFileAck = false;
    private String mPendingStartFilePath;

    private final PrompterProService.MeasureCallback mMeasureCb = new PrompterProService.MeasureCallback() {
        @Override
        public void onMeasured(int requestId, String filePath, String displayText, int totalLines, int maxVisibleLines) {
            if (requestId != mLastMeasureReqId) return;
            if (mFile == null) return;
            if (!TextUtils.equals(filePath, mFile.getAbsolutePath())) return;
            updateDisplayText(displayText == null ? "" : displayText);
        }

        @Override
        public void onMeasureError(int requestId, String filePath) {
            if (requestId != mLastMeasureReqId) return;
        }
    };

    private final PrompterProService.SeekListener mSeekListener = new PrompterProService.SeekListener() {
        @Override
        public void onSeekChanged(@Nullable String filePath, int startLine, int lineCount) {
            if (mFile == null) return;
            if (!TextUtils.equals(filePath, mFile.getAbsolutePath())) return;
            mHighlightStartLine = startLine;
            mHighlightLineCount = lineCount;
            applyHighlightAndScroll();
        }
    };

    private final PrompterProService.FollowHighlightListener mFollowHighlightListener = new PrompterProService.FollowHighlightListener() {
        @Override
        public void onFollowHighlightChanged(@Nullable String filePath, int startOffset, int endOffset) {
            if (filePath == null) {
                mFollowHighlightStartOffset = -1;
                mFollowHighlightEndOffset = -1;
                applyHighlightAndScroll();
                return;
            }
            if (mFile == null) return;
            if (!TextUtils.equals(filePath, mFile.getAbsolutePath())) return;
            mFollowHighlightStartOffset = startOffset;
            mFollowHighlightEndOffset = endOffset;
            applyHighlightAndScroll();
        }
    };

    private final PrompterProService.FollowStateListener mFollowStateListener = new PrompterProService.FollowStateListener() {
        @Override
        public void onFollowStateChanged(int state, @Nullable String detail) {
            mFollowState = state;
            mFollowStateDetail = detail;
            updateFollowStatusUi();
        }
    };

    private final PrompterProService.PrompterFileListener mPrompterFileListener = new PrompterProService.PrompterFileListener() {
        @Override
        public void onSetPrompterFileSuccess(@Nullable String filePath) {
            if (mFile == null) return;
            if (!TextUtils.equals(filePath, mFile.getAbsolutePath())) return;
            if (!mPendingStartAfterSetFileAck) {
                setStartingInProgress(false);
                syncUiStateFromService();
                return;
            }
            if (!TextUtils.equals(filePath, mPendingStartFilePath)) return;
            if (mService == null || !mServiceBound) return;
            setStartingInProgress(false);
            mPendingStartAfterSetFileAck = false;
            mPendingStartFilePath = null;
            mService.beginPromptSession(filePath);
            startTimerUi();
            setSwipeEnabled(true);
            if (mToggleBtn != null) mToggleBtn.setText(getString(R.string.prompter_btn_pause));
        }

        @Override
        public void onSetPrompterFileError(@Nullable String filePath, int code, @Nullable String msg) {
            if (mFile == null) return;
            if (!TextUtils.equals(filePath, mFile.getAbsolutePath())) return;
            if (TextUtils.equals(filePath, mPendingStartFilePath)) {
                mPendingStartAfterSetFileAck = false;
                mPendingStartFilePath = null;
            }
            setStartingInProgress(false);
            UserPromptHelper.showGenericFailure(
                    PrompterProLiveActivity.this,
                    "prompter.live.setFile",
                    code,
                    msg,
                    R.string.tips_remote_config_sync_failed
            );
            syncUiStateFromService();
        }
    };

    private final ServiceConnection mServiceConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            PrompterProService.LocalBinder binder = (PrompterProService.LocalBinder) service;
            mService = binder.getService();
            mServiceBound = true;
            if (mService != null) {
                mService.addSeekListener(mSeekListener);
                mService.addFollowHighlightListener(mFollowHighlightListener);
                mService.addFollowStateListener(mFollowStateListener);
                mService.setPrompterFileListener(mPrompterFileListener);
            }
            requestMeasure();
            applyFontLevel();
            syncUiStateFromService();
            maybeAutoStart();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mServiceBound = false;
            if (mService != null) {
                mService.removeSeekListener(mSeekListener);
                mService.removeFollowHighlightListener(mFollowHighlightListener);
                mService.removeFollowStateListener(mFollowStateListener);
                mService.setPrompterFileListener(null);
            }
            mService = null;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_prompter_pro_live);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mFontLevel = loadFontLevel();

        String path = getIntent() != null ? getIntent().getStringExtra(EXTRA_FILE_PATH) : null;
        if (!TextUtils.isEmpty(path)) {
            mFile = new File(path);
        }
        mAutoStart = getIntent() != null && getIntent().getBooleanExtra(EXTRA_AUTO_START, false);
        int startLine = getIntent() != null ? getIntent().getIntExtra(EXTRA_START_LINE, 0) : 0;
        mPendingStartLine = Math.max(0, startLine);

        mBackIv = findViewById(R.id.iv_back);
        mSettingsIv = findViewById(R.id.iv_settings);
        mBackIv.setOnClickListener(this);
        mSettingsIv.setOnClickListener(this);

        mTimerTv = findViewById(R.id.tv_live_timer);
        mFollowStatusContainer = findViewById(R.id.ll_live_follow_status);
        mFollowStatusDot = findViewById(R.id.v_live_follow_status_dot);
        mFollowStatusTv = findViewById(R.id.tv_live_follow_status);
        mContentTv = findViewById(R.id.tv_live_content);
        mContentSv = findViewById(R.id.sv_live_content);
        mGestureOverlay = findViewById(R.id.v_gesture_overlay);
        mToggleBtn = findViewById(R.id.btn_live_toggle);
        mEndBtn = findViewById(R.id.btn_live_end);
        mToggleBtn.setOnClickListener(this);
        mEndBtn.setOnClickListener(this);

        setupSwipePaging();

        mTimerTv.setText(formatElapsed(0L));
        mToggleBtn.setText(getString(R.string.prompter_btn_resume));
        setSwipeEnabled(false);
        applyFontLevel();
        loadFile();
    }

    @Override
    protected void onStart() {
        super.onStart();
        bindService(new Intent(this, PrompterProService.class), mServiceConn, BIND_AUTO_CREATE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        sLiveActivityForeground = true;
        int newFont = loadFontLevel();
        if (newFont != mFontLevel) {
            mFontLevel = newFont;
            applyFontLevel();
            requestMeasure();
        }
        if (mServiceBound && mService != null) {
            syncUiStateFromService();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        sLiveActivityForeground = false;
        if (mServiceBound && mService != null) {
            mService.removeSeekListener(mSeekListener);
            mService.removeFollowHighlightListener(mFollowHighlightListener);
            mService.removeFollowStateListener(mFollowStateListener);
            mService.setPrompterFileListener(null);
        }
        if (mServiceBound) {
            unbindService(mServiceConn);
            mServiceBound = false;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mUiHandler.removeCallbacksAndMessages(null);
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.iv_back) {
            confirmExitByBackIfNeeded();
            return;
        }
        if (id == R.id.iv_settings) {
            startActivity(new Intent(this, PrompterProSettingsActivity.class));
            return;
        }
        if (id == R.id.btn_live_toggle) {
            toggleRunPause();
            return;
        }
        if (id == R.id.btn_live_end) {
            endPrompterAndExit();
            return;
        }
    }

    @Override
    public void onBackPressed() {
        confirmExitByBackIfNeeded();
    }

    private void confirmExitByBackIfNeeded() {
        if (!isAnyPrompting()) {
            exitByBack();
            return;
        }
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.prompter_exit_dialog_title)
                .setMessage(getString(R.string.prompter_exit_dialog_message, getString(R.string.func_prompter)))
                .setPositiveButton(R.string.prompter_exit_dialog_direct_exit, (dialog, which) -> endPrompterAndExit())
                .setNegativeButton(R.string.prompter_exit_dialog_run_background, (dialog, which) -> exitByBack())
                .setNeutralButton(R.string.btn_cancel, null)
                .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void loadFile() {
        if (mFile == null || !mFile.exists()) {
            ToastUtil.toast(this, getString(R.string.prompter_file_load_err_2));
            finish();
            return;
        }
        mContentTv.setText(getString(R.string.prompter_loading));
    }

    private void applyFontLevel() {
        int baseFontPx = PrompterProService.fontSizePxForLevel(mFontLevel);
        mContentTv.post(new Runnable() {
            @Override
            public void run() {
                float scale = computePreviewScale();
                int scaledFontPx = Math.max(1, Math.round(baseFontPx * scale));
                mContentTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, scaledFontPx);
            }
        });
    }

    private void requestMeasure() {
        if (!mServiceBound || mService == null) return;
        if (mFile == null) return;
        int fontPx = PrompterProService.fontSizePxForLevel(mFontLevel);
        mLastMeasureReqId = mService.requestMeasure(mFile.getAbsolutePath(), fontPx, mMeasureCb);
    }

    private void setupSwipePaging() {
        float density = getResources().getDisplayMetrics().density;
        mSwipeTriggerDistancePx = 80f * density;

        View overlay = mGestureOverlay;
        if (overlay == null) return;
        overlay.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (!mSwipeEnabled) return false;
                if (PrompterProUtils.getMode() != 1) return false;
                if (event == null) return true;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: {
                        mSwipeStartY = event.getY();
                        mSwipeTriggeredThisGesture = false;
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        if (mSwipeTriggeredThisGesture) return true;
                        mSwipeTriggeredThisGesture = true;
                        float dy = event.getY() - mSwipeStartY;
                        if (Math.abs(dy) >= Math.max(1f, mSwipeTriggerDistancePx * 0.5f)) {
                            if (dy > 0f) {
                                seekPrevBySwipe();
                            } else {
                                seekNextBySwipe();
                            }
                        }
                        return true;
                    }
                    default:
                        return true;
                }
            }
        });
    }

    private void setSwipeEnabled(boolean enabled) {
        mSwipeEnabled = enabled && PrompterProUtils.getMode() == 1;
        if (mGestureOverlay != null) {
            mGestureOverlay.setVisibility(mSwipeEnabled ? View.VISIBLE : View.GONE);
        }
    }

    private void seekPrevBySwipe() {
        PrompterProService service = mService;
        if (service == null) return;
        service.seekPrevPage();
    }

    private void seekNextBySwipe() {
        PrompterProService service = mService;
        if (service == null) return;
        service.seekNextPage();
    }

    private void updateDisplayText(String displayText) {
        mDisplayText = displayText;
        mDisplayLineStartOffsets = buildLineStartOffsets(displayText);
        applyHighlightAndScroll();
    }

    private static int[] buildLineStartOffsets(String text) {
        if (text == null) return new int[]{0};
        int len = text.length();
        int lines = 1;
        for (int i = 0; i < len; i++) {
            if (text.charAt(i) == '\n') lines++;
        }
        int[] offsets = new int[lines];
        offsets[0] = 0;
        int idx = 1;
        for (int i = 0; i < len && idx < lines; i++) {
            if (text.charAt(i) == '\n') {
                offsets[idx++] = i + 1;
            }
        }
        return offsets;
    }

    private void applyHighlightAndScroll() {
        if (mContentTv == null) return;
        String text = mDisplayText;
        if (text == null) return;

        int[] lineOffsets = mDisplayLineStartOffsets;
        if (lineOffsets == null || lineOffsets.length == 0) {
            SpannableString ss = new SpannableString(text);
            if (PrompterProUtils.getMode() == 0) {
                int ulStart = clampInt(mFollowHighlightStartOffset, 0, text.length());
                int ulEnd = clampInt(mFollowHighlightEndOffset, ulStart, text.length());
                if (ulStart < ulEnd) {
                    ss.setSpan(new UnderlineSpan(), ulStart, ulEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            mContentTv.setText(ss);
            return;
        }

        int startLine = mHighlightStartLine;
        int lineCount = mHighlightLineCount;
        if (startLine < 0 || lineCount <= 0 || startLine >= lineOffsets.length) {
            SpannableString ss = new SpannableString(text);
            if (PrompterProUtils.getMode() == 0) {
                int ulStart = clampInt(mFollowHighlightStartOffset, 0, text.length());
                int ulEnd = clampInt(mFollowHighlightEndOffset, ulStart, text.length());
                if (ulStart < ulEnd) {
                    ss.setSpan(new UnderlineSpan(), ulStart, ulEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            mContentTv.setText(ss);
            return;
        }

        int endLineExclusive = Math.min(lineOffsets.length, startLine + lineCount);
        int startOffset = clampInt(lineOffsets[startLine], 0, text.length());
        int endOffset = endLineExclusive < lineOffsets.length ? clampInt(lineOffsets[endLineExclusive], startOffset, text.length()) : text.length();

        SpannableString ss = new SpannableString(text);
        int highlightColor = ContextCompat.getColor(this, R.color.bg_main_gradient_start);
        ss.setSpan(new BackgroundColorSpan(highlightColor), startOffset, endOffset, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

        if (PrompterProUtils.getMode() == 0) {
            int ulStart = clampInt(mFollowHighlightStartOffset, 0, text.length());
            int ulEnd = clampInt(mFollowHighlightEndOffset, ulStart, text.length());
            if (ulStart < ulEnd) {
                ss.setSpan(new UnderlineSpan(), ulStart, ulEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        mContentTv.setText(ss);

        ScrollView sv = mContentSv;
        if (sv == null) return;
        int centerLine = Math.min(lineOffsets.length - 1, startLine + (Math.max(1, lineCount) / 2));
        int centerOffset = clampInt(lineOffsets[centerLine], 0, text.length());
        mContentTv.post(new Runnable() {
            @Override
            public void run() {
                Layout layout = mContentTv.getLayout();
                if (layout == null) return;
                int layoutLine = layout.getLineForOffset(centerOffset);
                int lineTop = layout.getLineTop(layoutLine);
                int lineBottom = layout.getLineBottom(layoutLine);
                int lineCenterY = (lineTop + lineBottom) / 2;
                int targetY = lineCenterY - (sv.getHeight() / 2);
                int maxScrollY = Math.max(0, mContentTv.getHeight() - sv.getHeight());
                targetY = clampInt(targetY, 0, maxScrollY);
                sv.smoothScrollTo(0, targetY);
            }
        });
    }

    private float computePreviewScale() {
        int availW = getAvailableContentWidthPx();
        int remoteW = getRemoteContentWidthPx();
        if (availW <= 0 || remoteW <= 0) return 1f;
        float s = (float) availW / (float) remoteW;
        if (s < 0.5f) return 0.5f;
        if (s > 3f) return 3f;
        return s;
    }

    private int getRemoteContentWidthPx() {
        PrompterProService service = mService;
        if (service != null) {
            PrompterProService.TextLayoutAckSnapshot ack = service.getLastTextLayoutAckSnapshot();
            if (ack != null && ack.totalWidthPx > 0) {
                return ack.totalWidthPx;
            }
        }
        return PrompterProService.DEFAULT_TOTAL_WIDTH_PX;
    }

    private int getAvailableContentWidthPx() {
        if (mContentSv != null) {
            int w = mContentSv.getWidth() - mContentSv.getPaddingLeft() - mContentSv.getPaddingRight();
            if (w > 0) return w;
        }
        return getResources().getDisplayMetrics().widthPixels;
    }

    private void toggleRunPause() {
        if (mService == null || !mServiceBound) {
            ToastUtil.toast(this, getString(R.string.prompter_service_not_ready));
            return;
        }
        if (mFile == null) return;
        if (mStartingInProgress) {
            ToastUtil.toast(this, getString(R.string.prompter_starting_wait));
            return;
        }

        String runningPath = mService.getRunningDocPath();
        if (!TextUtils.isEmpty(runningPath) && !TextUtils.equals(runningPath, mFile.getAbsolutePath())) {
            ToastUtil.toast(this, getString(R.string.prompter_another_prompting));
            return;
        }

        if (!isPromptingThisDoc()) {
            startPrompterWithConflictCheck();
            return;
        }

        if (mService.isPromptTimerRunning()) {
            mService.pausePromptTimer();
            stopTimerUi();
            updateTimerUiOnce();
            setSwipeEnabled(false);
            if (mToggleBtn != null) mToggleBtn.setText(getString(R.string.prompter_btn_resume));
        } else {
            mService.resumePromptTimer();
            startTimerUi();
            setSwipeEnabled(true);
            if (mToggleBtn != null) mToggleBtn.setText(getString(R.string.prompter_btn_pause));
        }
    }

    private void startPrompterForThisDoc() {
        if (mService == null || !mServiceBound) return;
        if (mFile == null) return;
        String filePath = mFile.getAbsolutePath();
        setStartingInProgress(true);
        mPendingStartAfterSetFileAck = false;
        mPendingStartFilePath = filePath;
        mService.setViewPrompter(false, new PrompterProService.RemotePrepareCallback() {
            @Override
            public void onPrepared(boolean changed, @Nullable PrompterProService.TextLayoutAckSnapshot before, @Nullable PrompterProService.TextLayoutAckSnapshot after) {
                if (mService == null || !mServiceBound) return;
                if (mFile == null) return;
                if (!TextUtils.equals(filePath, mFile.getAbsolutePath())) return;
                if (changed) {
                    mService.remeasureSeekLayout(filePath);
                    requestMeasure();
                }
                mPendingStartAfterSetFileAck = true;
                mPendingStartFilePath = filePath;
                mService.startPrompterFileWithStartLine(filePath, mPendingStartLine);
                mPendingStartLine = 0;
            }

            @Override
            public void onError(int code, @Nullable String msg) {
                setStartingInProgress(false);
                mPendingStartAfterSetFileAck = false;
                mPendingStartFilePath = null;
                UserPromptHelper.showSetViewFailure(
                        PrompterProLiveActivity.this,
                        "prompter.live.remotePrepare",
                        code,
                        msg
                );
                syncUiStateFromService();
            }
        });
    }

    private void startSceneEntry() {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(this, R.string.tips_no_device_connected);
            return;
        }
        if (PrompterProUtils.getMode() == 0
                && !UserPromptHelper.ensureNetworkAvailable(this, "prompter.live.startSceneEntry")) {
            return;
        }
        DeviceManager.getInstance().requestSetView(VNConstant.View.PROMPTER, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                runOnUiThread(PrompterProLiveActivity.this::startPrompterForThisDoc);
            }

            @Override
            public void onError(int code, String msg) {
                runOnUiThread(() -> {
                    UserPromptHelper.showSetViewFailure(
                            PrompterProLiveActivity.this,
                            "prompter.live.setView",
                            code,
                            msg
                    );
                });
            }
        });
    }

    private void startPrompterWithConflictCheck() {
        int blockingViewId = resolveBlockingViewId();
        if (blockingViewId != VNConstant.View.HOME && blockingViewId != VNConstant.View.UNKNOWN) {
            showSwitchViewDialog(blockingViewId);
            return;
        }
        startSceneEntry();
    }

    private int resolveBlockingViewId() {
        int activeViewId = RemoteViewCoordinator.getActiveRemoteViewId();
        if (RemoteViewCoordinator.isBlockingView(activeViewId, VNConstant.View.PROMPTER)) {
            return activeViewId;
        }
        return VNConstant.View.HOME;
    }

    private void showSwitchViewDialog(int blockingViewId) {
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.stt_switch_scene_title)
                .setMessage(getString(
                        R.string.stt_switch_scene_message,
                        RemoteViewCoordinator.getViewTitle(this, blockingViewId),
                        getString(R.string.func_prompter)
                ))
                .setPositiveButton(R.string.stt_switch_scene_confirm,
                        (dialog, which) -> stopOtherSceneAndStartPrompter(blockingViewId))
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void stopOtherSceneAndStartPrompter(int blockingViewId) {
        RemoteViewCoordinator.stopViewAndGoHome(
                this,
                blockingViewId,
                () -> runOnUiThread(this::startSceneEntry),
                (code, msg) -> runOnUiThread(() -> UserPromptHelper.showSetViewFailure(
                        PrompterProLiveActivity.this,
                        "prompter.live.start",
                        code,
                        msg
                ))
        );
    }

    private void startTimerUi() {
        mUiHandler.removeCallbacks(mTimerRunnable);
        mUiHandler.post(mTimerRunnable);
    }

    private void stopTimerUi() {
        mUiHandler.removeCallbacks(mTimerRunnable);
    }

    private void updateTimerUiOnce() {
        PrompterProService service = mService;
        if (service == null || !mServiceBound) return;
        if (mTimerTv != null) {
            mTimerTv.setText(formatElapsed(service.getPromptElapsedMs()));
        }
    }

    private void endPrompterAndExit() {
        PrompterProService service = mService;
        if (service != null && mServiceBound) {
            service.setViewHome();
        }
        setSwipeEnabled(false);
        stopTimerUi();
        updateTimerUiOnce();
        finish();
    }

    private void exitByBack() {
        if (isAnyPrompting()) {
            Intent i = new Intent(this, PrompterProActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
            finish();
            return;
        }
        finish();
    }

    private boolean isPromptingThisDoc() {
        if (mService == null || mFile == null) return false;
        String running = mService.getRunningDocPath();
        return !TextUtils.isEmpty(running) && TextUtils.equals(running, mFile.getAbsolutePath());
    }

    private boolean isAnyPrompting() {
        if (mService == null) return false;
        return !TextUtils.isEmpty(mService.getRunningDocPath());
    }

    private void syncUiStateFromService() {
        syncFollowStateFromService();
        updateTimerUiOnce();
        if (mStartingInProgress) {
            stopTimerUi();
            setSwipeEnabled(false);
            if (mTimerTv != null) mTimerTv.setText(formatElapsed(0L));
            if (mToggleBtn != null) {
                mToggleBtn.setEnabled(false);
                mToggleBtn.setText(getString(R.string.prompter_btn_starting));
                applyToggleButtonStyle(true);
            }
            updateFollowStatusUi();
            return;
        }
        boolean promptingThis = isPromptingThisDoc();
        if (!promptingThis) {
            setSwipeEnabled(false);
            stopTimerUi();
            if (mTimerTv != null) mTimerTv.setText(formatElapsed(0L));
            if (mToggleBtn != null) {
                mToggleBtn.setEnabled(true);
                mToggleBtn.setText(getString(R.string.prompter_btn_resume));
                applyToggleButtonStyle(false);
            }
            updateFollowStatusUi();
            return;
        }
        PrompterProService service = mService;
        boolean running = service != null && mServiceBound && service.isPromptTimerRunning();
        if (running) {
            startTimerUi();
            setSwipeEnabled(true);
            if (mToggleBtn != null) {
                mToggleBtn.setEnabled(true);
                mToggleBtn.setText(getString(R.string.prompter_btn_pause));
                applyToggleButtonStyle(false);
            }
        } else {
            stopTimerUi();
            setSwipeEnabled(false);
            if (mToggleBtn != null) {
                mToggleBtn.setEnabled(true);
                mToggleBtn.setText(getString(R.string.prompter_btn_resume));
                applyToggleButtonStyle(false);
            }
        }
        updateFollowStatusUi();
    }

    private void setStartingInProgress(boolean starting) {
        mStartingInProgress = starting;
        if (mToggleBtn != null) {
            mToggleBtn.setEnabled(!starting);
            mToggleBtn.setText(getString(starting ? R.string.prompter_btn_starting : R.string.prompter_btn_resume));
            applyToggleButtonStyle(starting);
        }
        if (starting) {
            stopTimerUi();
            setSwipeEnabled(false);
            if (mTimerTv != null) mTimerTv.setText(formatElapsed(0L));
        }
        updateFollowStatusUi();
    }

    private void applyToggleButtonStyle(boolean starting) {
        if (mToggleBtn == null) {
            return;
        }
        mToggleBtn.setBackgroundResource(starting ? R.drawable.bg_prompter_btn_starting : R.drawable.bg_btn_normal);
        mToggleBtn.setTextColor(ContextCompat.getColor(this, R.color.white));
        mToggleBtn.setAlpha(1f);
    }

    private void maybeAutoStart() {
        if (mAutoStartHandled) return;
        if (!mAutoStart) return;
        if (!mServiceBound || mService == null) return;
        if (mFile == null) return;

        mAutoStartHandled = true;

        String runningPath = mService.getRunningDocPath();
        if (!TextUtils.isEmpty(runningPath) && !TextUtils.equals(runningPath, mFile.getAbsolutePath())) {
            ToastUtil.toast(this, getString(R.string.prompter_another_prompting));
            return;
        }
        if (!isPromptingThisDoc()) {
            startPrompterWithConflictCheck();
        }
    }

    private int loadFontLevel() {
        return PrompterProUtils.getFontLevel();
    }

    private void syncFollowStateFromService() {
        PrompterProService service = mService;
        if (service == null || !mServiceBound) {
            mFollowState = PrompterProService.FOLLOW_STATE_IDLE;
            mFollowStateDetail = null;
            return;
        }
        mFollowState = service.getFollowState();
        mFollowStateDetail = service.getFollowStateDetail();
    }

    private void updateFollowStatusUi() {
        View statusContainer = mFollowStatusContainer;
        TextView statusView = mFollowStatusTv;
        View statusDot = mFollowStatusDot;
        if (statusView == null || statusContainer == null || statusDot == null) return;
        if (PrompterProUtils.getMode() != 0) {
            statusContainer.setVisibility(View.GONE);
            return;
        }
        statusContainer.setVisibility(View.VISIBLE);
        int colorRes = R.color.title_color_dark;
        int textRes = R.string.prompter_follow_status_idle;
        String text = null;
        if (mStartingInProgress) {
            textRes = R.string.prompter_follow_status_preparing;
            colorRes = R.color.title_color_dark;
        } else if (!isPromptingThisDoc()) {
            textRes = R.string.prompter_follow_status_idle;
            colorRes = R.color.title_color_dark;
        } else {
            switch (mFollowState) {
                case PrompterProService.FOLLOW_STATE_STARTING:
                    textRes = R.string.prompter_follow_status_starting;
                    colorRes = R.color.title_color_dark;
                    break;
                case PrompterProService.FOLLOW_STATE_LISTENING:
                    textRes = R.string.prompter_follow_status_listening;
                    colorRes = R.color.title_color_dark;
                    break;
                case PrompterProService.FOLLOW_STATE_WORKING:
                    textRes = R.string.prompter_follow_status_working;
                    colorRes = R.color.venus_green;
                    break;
                case PrompterProService.FOLLOW_STATE_PAUSED:
                    textRes = R.string.prompter_follow_status_paused;
                    colorRes = R.color.title_color_dark;
                    break;
                case PrompterProService.FOLLOW_STATE_ERROR:
                    colorRes = R.color.ffff5d5d;
                    if (TextUtils.isEmpty(mFollowStateDetail)) {
                        textRes = R.string.prompter_follow_status_error;
                    } else {
                        text = getString(R.string.prompter_follow_status_error_with_detail, mFollowStateDetail);
                    }
                    break;
                default:
                    textRes = R.string.prompter_follow_status_idle;
                    colorRes = R.color.title_color_dark;
                    break;
            }
        }
        statusView.setText(text != null ? text : getString(textRes));
        int color = ContextCompat.getColor(this, colorRes);
        statusView.setTextColor(color);
        Drawable dotBg = statusDot.getBackground();
        if (dotBg != null) {
            Drawable wrapped = DrawableCompat.wrap(dotBg.mutate());
            DrawableCompat.setTint(wrapped, color);
            statusDot.setBackground(wrapped);
        }
    }

    private static int clampInt(int v, int min, int max) {
        return PrompterProUtils.clampInt(v, min, max);
    }

    private String formatElapsed(long elapsedMs) {
        long totalSeconds = Math.max(0, elapsedMs / 1000L);
        long h = totalSeconds / 3600L;
        long m = (totalSeconds % 3600L) / 60L;
        long s = totalSeconds % 60L;
        return String.format(Locale.getDefault(), TIME_HMS_FORMAT, h, m, s);
    }
}
