package com.jueyuantech.glasses.scene.prompter;

import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.scene.RemoteViewCoordinator;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.VNConstant;

import java.io.File;

public class PrompterProPreviewActivity extends AppCompatActivity implements View.OnClickListener {

    private static final String EXTRA_FILE_PATH = "extra_file_path";
    private static final String EXTRA_AUTO_START = "extra_auto_start";
    private static final String EXTRA_START_LINE = "extra_start_line";
    private static final int REQ_EDIT = 1;
    private static final int MODE_FOLLOW = 0;

    private ImageView mBackIv;
    private ImageView mSettingsIv;
    private TextView mDocNameTv;
    private TextView mWordCountTv;
    private TextView mContentTv;
    private ScrollView mContentSv;
    private TextView mStartLineHintTv;
    private SeekBar mFontSb;
    private Button mEditBtn;
    private Button mStartBtn;

    private File mFile;
    private int mFontLevel = 1;
    private PrompterProService mService;
    private boolean mServiceBound;
    private int mLastMeasureReqId = 0;
    private int mMeasuredTotalLines = 0;
    private int mMeasuredVisibleLines = 0;
    private int mSelectedStartLine = 0;
    private boolean mStartLinePicked;

    private final PrompterProService.MeasureCallback mMeasureCb = new PrompterProService.MeasureCallback() {
        @Override
        public void onMeasured(int requestId, String filePath, String displayText, int totalLines, int maxVisibleLines) {
            if (requestId != mLastMeasureReqId) return;
            if (mFile == null) return;
            if (!TextUtils.equals(filePath, mFile.getAbsolutePath())) return;
            String safeText = displayText == null ? "" : displayText;
            mMeasuredTotalLines = Math.max(0, totalLines);
            mMeasuredVisibleLines = Math.max(0, maxVisibleLines);
            updateWordCount(safeText, mMeasuredTotalLines, mMeasuredVisibleLines);
            mContentTv.post(new Runnable() {
                @Override
                public void run() {
                    if (mSelectedStartLine >= mMeasuredTotalLines && mMeasuredTotalLines > 0) {
                        clearSelectedStartLine(false);
                    }
                    refreshDisplayTextWithHighlight(safeText);
                }
            });
        }

        @Override
        public void onMeasureError(int requestId, String filePath) {
            if (requestId != mLastMeasureReqId) return;
            if (mFile == null) return;
            if (!TextUtils.equals(filePath, mFile.getAbsolutePath())) return;
            mMeasuredTotalLines = 0;
            mMeasuredVisibleLines = 0;
            updateWordCount("", 0, 0);
            ToastUtil.toast(PrompterProPreviewActivity.this, getString(R.string.prompter_file_load_err_1));
        }
    };

    private final ServiceConnection mServiceConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            PrompterProService.LocalBinder binder = (PrompterProService.LocalBinder) service;
            mService = binder.getService();
            mServiceBound = true;
            requestMeasure();
            applyFontLevel();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mServiceBound = false;
            mService = null;
        }
    };

    public static Intent newIntent(AppCompatActivity activity, String filePath) {
        Intent i = new Intent(activity, PrompterProPreviewActivity.class);
        i.putExtra(EXTRA_FILE_PATH, filePath);
        return i;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_prompter_pro_preview);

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

        mBackIv = findViewById(R.id.iv_back);
        mSettingsIv = findViewById(R.id.iv_settings);
        mBackIv.setOnClickListener(this);
        mSettingsIv.setOnClickListener(this);

        mDocNameTv = findViewById(R.id.tv_preview_doc_name);
        mWordCountTv = findViewById(R.id.tv_preview_word_count);
        mContentTv = findViewById(R.id.tv_preview_content);
        mContentSv = findViewById(R.id.sv_preview_content);
        mStartLineHintTv = findViewById(R.id.tv_preview_start_line_hint);
        mFontSb = findViewById(R.id.sb_font_preview);
        mEditBtn = findViewById(R.id.btn_preview_edit);
        mStartBtn = findViewById(R.id.btn_preview_start);
        mEditBtn.setOnClickListener(this);
        mStartBtn.setOnClickListener(this);
        mContentTv.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (mSelectedStartLine > 0) {
                    CharSequence current = mContentTv.getText();
                    if (current != null) {
                        refreshDisplayTextWithHighlight(current.toString());
                    }
                }
            }
        });

        mContentSv.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event == null) return false;
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    mContentTouchDownX = event.getX();
                    mContentTouchDownY = event.getY();
                    mContentTouchDownMs = System.currentTimeMillis();
                } else if (action == MotionEvent.ACTION_UP) {
                    long elapsed = System.currentTimeMillis() - mContentTouchDownMs;
                    float dx = Math.abs(event.getX() - mContentTouchDownX);
                    float dy = Math.abs(event.getY() - mContentTouchDownY);
                    if (elapsed <= CONTENT_TAP_TIMEOUT_MS
                            && dx <= CONTENT_TAP_SLOP
                            && dy <= CONTENT_TAP_SLOP) {
                        float[] touchPtInTv = new float[2];
                        touchPtInTv[0] = event.getRawX();
                        touchPtInTv[1] = event.getRawY();
                        int[] tvScreenLoc = new int[2];
                        mContentTv.getLocationOnScreen(tvScreenLoc);
                        float xInTv = touchPtInTv[0] - tvScreenLoc[0];
                        float yInTv = touchPtInTv[1] - tvScreenLoc[1];
                        if (xInTv >= 0 && xInTv <= mContentTv.getWidth()
                                && yInTv >= 0 && yInTv <= mContentTv.getHeight()) {
                            handleContentClick((int) xInTv, (int) yInTv);
                        }
                    }
                }
                return false;
            }
        });

        mFontSb.setMax(PrompterProUtils.FONT_LEVEL_MAX);
        mFontSb.setProgress(mFontLevel);
        mFontSb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                int level = clampInt(progress, PrompterProUtils.FONT_LEVEL_MIN, PrompterProUtils.FONT_LEVEL_MAX);
                if (mFontLevel == level) return;
                mFontLevel = level;
                PrompterProUtils.setFontLevel(mFontLevel);
                applyFontLevel();
                clearSelectedStartLine(true);
                requestMeasure();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int snapped = clampInt(seekBar.getProgress(), PrompterProUtils.FONT_LEVEL_MIN, PrompterProUtils.FONT_LEVEL_MAX);
                if (seekBar.getProgress() != snapped) {
                    seekBar.setProgress(snapped);
                }
            }
        });

        applyFontLevel();
        loadFile();
        updateStartLineHintText();
    }

    @Override
    protected void onStart() {
        super.onStart();
        bindService(new Intent(this, PrompterProService.class), mServiceConn, BIND_AUTO_CREATE);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (mServiceBound) {
            unbindService(mServiceConn);
            mServiceBound = false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        int newLevel = loadFontLevel();
        if (newLevel != mFontLevel) {
            mFontLevel = newLevel;
            mFontSb.setProgress(mFontLevel);
            applyFontLevel();
            clearSelectedStartLine(false);
            requestMeasure();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_EDIT) return;
        if (resultCode != RESULT_OK) return;
        if (data == null) return;
        String path = data.getStringExtra(EXTRA_FILE_PATH);
        if (TextUtils.isEmpty(path)) return;
        mFile = new File(path);
        loadFile();
        clearSelectedStartLine(false);
        requestMeasure();
    }

    private float mContentTouchDownX;
    private float mContentTouchDownY;
    private long mContentTouchDownMs;

    private static final int CONTENT_TAP_SLOP = 12;
    private static final long CONTENT_TAP_TIMEOUT_MS = 350L;

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.iv_back) {
            finish();
            return;
        }
        if (id == R.id.iv_settings) {
            startActivity(new Intent(this, PrompterProSettingsActivity.class));
            return;
        }
        if (id == R.id.btn_preview_edit) {
            if (mFile == null) return;
            Intent i = new Intent(this, PrompterProEditActivity.class);
            i.putExtra(EXTRA_FILE_PATH, mFile.getAbsolutePath());
            startActivityForResult(i, REQ_EDIT);
            return;
        }
        if (id == R.id.btn_preview_start) {
            if (mFile == null) return;
            if (PrompterProUtils.getMode() == MODE_FOLLOW
                    && !UserPromptHelper.ensureNetworkAvailable(this, "prompter.preview.start")) {
                return;
            }
            startLiveWithConflictCheck();
            return;
        }
    }

    private void startLiveWithConflictCheck() {
        int activeViewId = RemoteViewCoordinator.getActiveRemoteViewId();
        if (!RemoteViewCoordinator.isBlockingView(activeViewId, VNConstant.View.PROMPTER)) {
            openLive(true);
            return;
        }
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.stt_switch_scene_title)
                .setMessage(getString(
                        R.string.stt_switch_scene_message,
                        RemoteViewCoordinator.getViewTitle(this, activeViewId),
                        getString(R.string.func_prompter)
                ))
                .setPositiveButton(R.string.stt_switch_scene_confirm,
                        (dialog, which) -> stopOtherViewAndOpenLive(activeViewId))
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void stopOtherViewAndOpenLive(int blockingViewId) {
        RemoteViewCoordinator.stopViewAndGoHome(
                this,
                blockingViewId,
                () -> runOnUiThread(() -> openLive(true)),
                (code, msg) -> runOnUiThread(() -> UserPromptHelper.showSetViewFailure(
                        PrompterProPreviewActivity.this,
                        "prompter.preview.start",
                        code,
                        msg
                ))
        );
    }

    private void openLive(boolean autoStart) {
        if (mFile == null) return;
        int total = Math.max(0, mMeasuredTotalLines);
        int visible = Math.max(0, mMeasuredVisibleLines);
        int upper;
        if (total <= 0) {
            upper = 0;
        } else if (visible <= 0 || total <= visible) {
            upper = total - 1;
        } else {
            upper = total - visible + 1;
        }
        int safeStartLine = clampInt(mSelectedStartLine, 0, Math.max(0, upper));
        Intent i = new Intent(this, PrompterProLiveActivity.class);
        i.putExtra(EXTRA_FILE_PATH, mFile.getAbsolutePath());
        i.putExtra(EXTRA_AUTO_START, autoStart);
        i.putExtra(EXTRA_START_LINE, safeStartLine);
        startActivity(i);
    }

    private void loadFile() {
        if (mFile == null || !mFile.exists()) {
            ToastUtil.toast(this, getString(R.string.prompter_file_load_err_2));
            finish();
            return;
        }
        mDocNameTv.setText(mFile.getName());
        mMeasuredTotalLines = 0;
        mMeasuredVisibleLines = 0;
        updateWordCount("", 0, 0);
        mContentTv.setText(getString(R.string.prompter_loading));
        clearSelectedStartLine(false);
    }

    private void applyFontLevel() {
        int baseFontPx = PrompterProService.fontSizePxForLevel(mFontLevel);
        mContentTv.post(new Runnable() {
            @Override
            public void run() {
                float scale = computePreviewScale();
                int scaledFontPx = Math.max(1, Math.round(baseFontPx * scale));
                int scaledLineSpacePx = Math.max(0, Math.round(PrompterProService.DEFAULT_LINE_SPACE_PX * scale));
                mContentTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, scaledFontPx);
                mContentTv.setLineSpacing(scaledLineSpacePx, 1f);
                CharSequence current = mContentTv.getText();
                if (current != null) {
                    refreshDisplayTextWithHighlight(current.toString());
                }
            }
        });
    }

    private void requestMeasure() {
        if (!mServiceBound || mService == null) return;
        if (mFile == null) return;
        int fontPx = PrompterProService.fontSizePxForLevel(mFontLevel);
        mLastMeasureReqId = mService.requestMeasureWithDefaultTextLayout(mFile.getAbsolutePath(), fontPx, mMeasureCb);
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
        return PrompterProService.DEFAULT_TOTAL_WIDTH_PX;
    }

    private int getAvailableContentWidthPx() {
        if (mContentSv != null) {
            int w = mContentSv.getWidth() - mContentSv.getPaddingLeft() - mContentSv.getPaddingRight();
            if (w > 0) return w;
        }
        return getResources().getDisplayMetrics().widthPixels;
    }

    private int loadFontLevel() {
        return PrompterProUtils.getFontLevel();
    }

    private void updateWordCount(String displayText, int totalLines, int visibleLines) {
        if (mWordCountTv == null) return;
        int count = countNonWhitespaceChars(displayText);
        int pages = computeEstimatedPageCount(totalLines, visibleLines);
        mWordCountTv.setText(getString(R.string.prompter_word_count_format, count, visibleLines, pages));
    }

    private void handleContentClick(int touchXInTv, int touchYInTv) {
        Layout layout = mContentTv.getLayout();
        if (layout == null) return;
        int lineCount = layout.getLineCount();
        if (lineCount <= 0) return;
        int line;
        try {
            int offset = mContentTv.getOffsetForPosition(touchXInTv, touchYInTv);
            if (offset < 0) offset = 0;
            if (offset > layout.getText().length()) offset = layout.getText().length();
            line = layout.getLineForOffset(offset);
        } catch (Throwable ignored) {
            line = 0;
        }
        int safeMaxLine = mMeasuredTotalLines > 0
                ? Math.min(mMeasuredTotalLines - 1, lineCount - 1)
                : lineCount - 1;
        if (safeMaxLine < 0) return;
        line = clampInt(line, 0, safeMaxLine);
        mSelectedStartLine = line;
        mStartLinePicked = true;
        CharSequence current = mContentTv.getText();
        refreshDisplayTextWithHighlight(current != null ? current.toString() : "");
        updateStartLineHintText();
    }

    private void clearSelectedStartLine(boolean showToast) {
        mSelectedStartLine = 0;
        mStartLinePicked = false;
        CharSequence current = mContentTv.getText();
        if (current != null) {
            mContentTv.setText(current.toString());
        }
        updateStartLineHintText();
        if (showToast) {
            ToastUtil.toast(this, "字号已调整，起始位置已重置");
        }
    }

    private void refreshDisplayTextWithHighlight(String rawText) {
        if (mContentTv == null) return;
        if (TextUtils.isEmpty(rawText)) {
            mContentTv.setText("");
            return;
        }
        if (mSelectedStartLine < 0 || !mStartLinePicked) {
            mContentTv.setText(rawText);
            return;
        }
        Layout layout = mContentTv.getLayout();
        int lineCount = layout != null ? layout.getLineCount() : 0;
        if (layout == null || lineCount <= 0) {
            final String finalRawText = rawText;
            mContentTv.post(new Runnable() {
                @Override
                public void run() {
                    refreshDisplayTextWithHighlight(finalRawText);
                }
            });
            return;
        }
        int upperBound = mMeasuredTotalLines > 0
                ? Math.min(mMeasuredTotalLines - 1, lineCount - 1)
                : lineCount - 1;
        int safeLine = clampInt(mSelectedStartLine, 0, Math.max(0, upperBound));
        SpannableString sp = new SpannableString(rawText);
        CharacterStyle[] oldSpans = sp.getSpans(0, sp.length(), CharacterStyle.class);
        if (oldSpans != null) {
            for (CharacterStyle oldSpan : oldSpans) {
                sp.removeSpan(oldSpan);
            }
        }
        int spanStart;
        int spanEnd;
        try {
            spanStart = layout.getLineStart(safeLine);
            spanEnd = layout.getLineEnd(safeLine);
        } catch (Throwable ignored) {
            mContentTv.setText(rawText);
            return;
        }
        if (spanStart < 0) spanStart = 0;
        if (spanEnd > rawText.length()) spanEnd = rawText.length();
        if (spanStart < spanEnd) {
            int color;
            try {
                color = ContextCompat.getColor(this, R.color.venus_green);
            } catch (Throwable ignored) {
                color = 0xFF0076FF;
            }
            sp.setSpan(new ForegroundColorSpan(color), spanStart, spanEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        final int savedSvScrollX = mContentSv != null ? mContentSv.getScrollX() : 0;
        final int savedSvScrollY = mContentSv != null ? mContentSv.getScrollY() : 0;
        final int savedTvScrollY = mContentTv.getScrollY();
        final int savedTvScrollX = mContentTv.getScrollX();
        mContentTv.setText(sp);
        if (mContentSv != null) {
            mContentSv.post(new Runnable() {
                @Override
                public void run() {
                    mContentSv.scrollTo(savedSvScrollX, savedSvScrollY);
                    mContentTv.scrollTo(savedTvScrollX, savedTvScrollY);
                }
            });
        }
    }

    private void updateStartLineHintText() {
        if (mStartLineHintTv == null) return;
        if (!mStartLinePicked) {
            mStartLineHintTv.setVisibility(View.GONE);
            return;
        }
        int displayLine = Math.max(1, mSelectedStartLine + 1);
        mStartLineHintTv.setText("从第 " + displayLine + " 行开始");
        mStartLineHintTv.setVisibility(View.VISIBLE);
    }

    private static int computeEstimatedPageCount(int totalLines, int visibleLines) {
        if (totalLines <= 0 || visibleLines <= 0) return 0;
        return (totalLines + visibleLines - 1) / visibleLines;
    }

    private static int countNonWhitespaceChars(String s) {
        if (TextUtils.isEmpty(s)) return 0;
        long c = s.codePoints().filter(cp -> !Character.isWhitespace(cp)).count();
        if (c > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return (int) c;
    }

    private static int clampInt(int v, int min, int max) {
        return PrompterProUtils.clampInt(v, min, max);
    }
}
