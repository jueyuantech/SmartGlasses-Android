package com.jueyuantech.glasses.scene.prompter;

import android.content.DialogInterface;
import android.os.Build;
import android.os.Bundle;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.TestModeGate;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.bean.VNFile;
import com.jueyuantech.venussdk.bean.VNRomUsage;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.util.List;
import java.util.Locale;

import java.util.List;

public class PrompterProSettingsActivity extends AppCompatActivity implements View.OnClickListener {

    private static final String VN_DIR = "/jyt_d/apps/prompter";

    private interface RuntimeConfigChangeInvoker {
        void invoke(PrompterProService.RuntimeConfigChangeCallback callback);
    }

    private ImageView mBackIv;
    private ImageView mSettingsIv;
    private Button mBtnClearRemote;
    private SeekBar mFontSb;
    private SeekBar mAutoSpeedSb;
    private RadioGroup mModeRg;
    private RadioButton mModeFollowRb;
    private RadioButton mModeManualRb;
    private RadioButton mModeAutoRb;
    private View mModeAutoSpeedContainer;
    private View mModeFollowContainer;
    private TextView mModePlaceholderTv;
    private final TextView[] mAutoSpeedLabels = new TextView[5];

    private RadioGroup mFollowLinesRg;
    private RadioButton mFollowLines1Rb;
    private RadioButton mFollowLines2Rb;
    private RadioButton mFollowLines3Rb;
    private RadioGroup mFollowPositionRg;
    private RadioButton mFollowPositionTopRb;
    private RadioButton mFollowPositionCenterRb;
    private RadioButton mFollowPositionBottomRb;
    private View mFollowAlignWindowContainer;
    private SeekBar mFollowAlignBackSb;
    private TextView mFollowAlignBack0Tv;
    private TextView mFollowAlignBack50Tv;
    private TextView mFollowAlignBack100Tv;
    private SeekBar mFollowAlignFwdSb;
    private TextView mFollowAlignFwd50Tv;
    private TextView mFollowAlignFwd100Tv;
    private TextView mFollowAlignFwd150Tv;
    private TextView mFollowAlignFwd200Tv;
    private TextView mFollowAlignFwd250Tv;

    private int mFontLevel = 1;
    private int mMode = 0;
    private int mAutoSpeedLevel = 1;
    private int mFollowHighlightLines = 3;
    private int mFollowHighlightPosition = PrompterProUtils.FOLLOW_POSITION_CENTER;
    private int mFollowBackWindowLevel = PrompterProUtils.FOLLOW_BACK_WINDOW_DEFAULT_LEVEL;
    private int mFollowFwdWindowLevel = PrompterProUtils.FOLLOW_FWD_WINDOW_DEFAULT_LEVEL;
    private PrompterProService mService;
    private boolean mServiceBound;
    private boolean mLocked;
    private boolean mRuntimeConfigChangeInProgress;
    private AlertDialog mRuntimeConfigProgressDialog;
    private String mPendingRomSummary;
    private boolean mPendingHasRemoteFiles = true;
    private long mPendingRemoteSize;
    private int mPendingClearQueries;
    private boolean mClearLoading = false;
    private boolean mPendingRomOk = false;

    private final ServiceConnection mServiceConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            PrompterProService.LocalBinder binder = (PrompterProService.LocalBinder) service;
            mService = binder.getService();
            mServiceBound = true;
            refreshUiFromStorageAndService();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mServiceBound = false;
            mService = null;
            refreshUiFromStorageAndService();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_prompter_pro_settings);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mFontLevel = PrompterProUtils.getFontLevel();
        mMode = PrompterProUtils.getMode();
        mAutoSpeedLevel = PrompterProUtils.getAutoPageSpeedLevel();
        mFollowHighlightLines = PrompterProUtils.getFollowHighlightLines();
        mFollowHighlightPosition = PrompterProUtils.getFollowHighlightPosition();
        mFollowBackWindowLevel = PrompterProUtils.getFollowBackWindowLevel();
        mFollowFwdWindowLevel = PrompterProUtils.getFollowFwdWindowLevel();

        mBackIv = findViewById(R.id.iv_back);
        mSettingsIv = findViewById(R.id.iv_settings);
        mBtnClearRemote = findViewById(R.id.btn_clear_remote_prompter);
        mBackIv.setOnClickListener(this);
        mSettingsIv.setOnClickListener(this);
        mBtnClearRemote.setOnClickListener(this);

        mFontSb = findViewById(R.id.sb_font_settings);
        mFontSb.setMax(PrompterProUtils.FONT_LEVEL_MAX);
        mFontSb.setProgress(mFontLevel);
        mFontSb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (mRuntimeConfigChangeInProgress) {
                    seekBar.setProgress(PrompterProUtils.getFontLevel());
                    return;
                }
                int level = clampInt(progress, PrompterProUtils.FONT_LEVEL_MIN, PrompterProUtils.FONT_LEVEL_MAX);
                mFontLevel = level;
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (mRuntimeConfigChangeInProgress) {
                    seekBar.setProgress(PrompterProUtils.getFontLevel());
                    return;
                }
                int snapped = clampInt(seekBar.getProgress(), PrompterProUtils.FONT_LEVEL_MIN, PrompterProUtils.FONT_LEVEL_MAX);
                if (seekBar.getProgress() != snapped) {
                    seekBar.setProgress(snapped);
                }
                commitFontLevelChange(snapped);
            }
        });

        mModeAutoSpeedContainer = findViewById(R.id.ll_mode_auto_speed_settings);
        mModeFollowContainer = findViewById(R.id.ll_mode_follow_settings);
        mModePlaceholderTv = findViewById(R.id.tv_mode_placeholder);
        mAutoSpeedSb = findViewById(R.id.sb_auto_speed_settings);
        mAutoSpeedLabels[0] = findViewById(R.id.tv_auto_speed_1);
        mAutoSpeedLabels[1] = findViewById(R.id.tv_auto_speed_2);
        mAutoSpeedLabels[2] = findViewById(R.id.tv_auto_speed_3);
        mAutoSpeedLabels[3] = findViewById(R.id.tv_auto_speed_4);
        mAutoSpeedLabels[4] = findViewById(R.id.tv_auto_speed_5);
        bindAutoSpeedLabels();
        mAutoSpeedSb.setMax(Math.max(0, PrompterProUtils.getAutoPageSpeedLevelCount() - 1));
        mAutoSpeedSb.setProgress(mAutoSpeedLevel);
        mAutoSpeedSb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (mRuntimeConfigChangeInProgress) {
                    seekBar.setProgress(mAutoSpeedLevel);
                    return;
                }
                int safeLevel = clampInt(progress, 0, Math.max(0, PrompterProUtils.getAutoPageSpeedLevelCount() - 1));
                if (mAutoSpeedLevel != safeLevel) {
                    mAutoSpeedLevel = safeLevel;
                    syncAutoSpeedLabels();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (mRuntimeConfigChangeInProgress) {
                    seekBar.setProgress(mAutoSpeedLevel);
                    return;
                }
                int snapped = clampInt(seekBar.getProgress(), 0, Math.max(0, PrompterProUtils.getAutoPageSpeedLevelCount() - 1));
                if (seekBar.getProgress() != snapped) {
                    seekBar.setProgress(snapped);
                }
                commitAutoSpeedLevelChange(snapped);
            }
        });

        mFollowLinesRg = findViewById(R.id.rg_follow_highlight_lines);
        mFollowLines1Rb = findViewById(R.id.rb_follow_lines_1);
        mFollowLines2Rb = findViewById(R.id.rb_follow_lines_2);
        mFollowLines3Rb = findViewById(R.id.rb_follow_lines_3);
        syncFollowLinesRadioChecked();
        mFollowLinesRg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (mRuntimeConfigChangeInProgress) {
                    syncFollowLinesRadioChecked();
                    return;
                }
                int newLines = 2;
                if (checkedId == R.id.rb_follow_lines_2) newLines = 3;
                if (checkedId == R.id.rb_follow_lines_3) newLines = 4;
                if (mFollowHighlightLines == newLines) return;
                commitFollowDisplayConfigChange(newLines, mFollowHighlightPosition);
            }
        });

        mFollowPositionRg = findViewById(R.id.rg_follow_highlight_position);
        mFollowPositionTopRb = findViewById(R.id.rb_follow_position_top);
        mFollowPositionCenterRb = findViewById(R.id.rb_follow_position_center);
        mFollowPositionBottomRb = findViewById(R.id.rb_follow_position_bottom);
        syncFollowPositionRadioChecked();
        mFollowPositionRg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (mRuntimeConfigChangeInProgress) {
                    syncFollowPositionRadioChecked();
                    return;
                }
                int newPos = PrompterProUtils.FOLLOW_POSITION_TOP;
                if (checkedId == R.id.rb_follow_position_center) newPos = PrompterProUtils.FOLLOW_POSITION_CENTER;
                if (checkedId == R.id.rb_follow_position_bottom) newPos = PrompterProUtils.FOLLOW_POSITION_BOTTOM;
                if (mFollowHighlightPosition == newPos) return;
                commitFollowDisplayConfigChange(mFollowHighlightLines, newPos);
            }
        });

        mFollowAlignWindowContainer = findViewById(R.id.ll_follow_align_window_container);
        mFollowAlignBackSb = findViewById(R.id.sb_follow_align_back);
        mFollowAlignBack0Tv = findViewById(R.id.tv_follow_align_back_0);
        mFollowAlignBack50Tv = findViewById(R.id.tv_follow_align_back_50);
        mFollowAlignBack100Tv = findViewById(R.id.tv_follow_align_back_100);
        mFollowAlignFwdSb = findViewById(R.id.sb_follow_align_fwd);
        mFollowAlignFwd50Tv = findViewById(R.id.tv_follow_align_fwd_50);
        mFollowAlignFwd100Tv = findViewById(R.id.tv_follow_align_fwd_100);
        mFollowAlignFwd150Tv = findViewById(R.id.tv_follow_align_fwd_150);
        mFollowAlignFwd200Tv = findViewById(R.id.tv_follow_align_fwd_200);
        mFollowAlignFwd250Tv = findViewById(R.id.tv_follow_align_fwd_250);
        syncFollowAlignBackSeekBar();
        syncFollowAlignFwdSeekBar();
        syncFollowAlignTestModeVisibility();
        mFollowAlignBackSb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || mLocked) {
                    syncFollowAlignBackSeekBar();
                    return;
                }
                int newLevel = clampInt(progress, 0, Math.max(0, PrompterProUtils.getFollowBackWindowLevelCount() - 1));
                if (mFollowBackWindowLevel == newLevel) return;
                mFollowBackWindowLevel = newLevel;
                PrompterProUtils.setFollowBackWindowLevel(newLevel);
                notifyServiceFollowConfigChanged();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        mFollowAlignFwdSb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || mLocked) {
                    syncFollowAlignFwdSeekBar();
                    return;
                }
                int newLevel = clampInt(progress, 0, Math.max(0, PrompterProUtils.getFollowFwdWindowLevelCount() - 1));
                if (mFollowFwdWindowLevel == newLevel) return;
                mFollowFwdWindowLevel = newLevel;
                PrompterProUtils.setFollowFwdWindowLevel(newLevel);
                notifyServiceFollowConfigChanged();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        mModeRg = findViewById(R.id.rg_mode);
        mModeFollowRb = findViewById(R.id.rb_mode_follow);
        mModeManualRb = findViewById(R.id.rb_mode_manual);
        mModeAutoRb = findViewById(R.id.rb_mode_auto);
        if (mMode == 0) mModeFollowRb.setChecked(true);
        if (mMode == 1) mModeManualRb.setChecked(true);
        if (mMode == 2) mModeAutoRb.setChecked(true);

        mModeRg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (mRuntimeConfigChangeInProgress) {
                    syncModeRadioChecked();
                    return;
                }
                int newMode = 0;
                if (checkedId == R.id.rb_mode_manual) newMode = 1;
                if (checkedId == R.id.rb_mode_auto) newMode = 2;
                if (mMode == newMode) return;
                commitModeChange(newMode);
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        bindService(new Intent(this, PrompterProService.class), mServiceConn, BIND_AUTO_CREATE);
    }

    @Override
    protected void onStop() {
        dismissRuntimeConfigProgressDialog();
        super.onStop();
        if (mServiceBound) {
            unbindService(mServiceConn);
            mServiceBound = false;
        }
        mService = null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshUiFromStorageAndService();
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.iv_back) {
            finish();
            return;
        }
        if (id == R.id.iv_settings) {
            return;
        }
        if (id == R.id.btn_clear_remote_prompter) {
            onClearRemoteClicked();
            return;
        }
    }

    private void onClearRemoteClicked() {
        if (mClearLoading) {
            return;
        }
        if (mService != null && mService.isPrompterInProgress()) {
            ToastUtil.toast(this, getString(R.string.prompter_another_prompting));
            return;
        }
        mClearLoading = true;
        mPendingRomOk = false;
        mPendingRomSummary = getString(R.string.prompter_rom_usage_unavailable);
        mPendingHasRemoteFiles = false;
        mPendingRemoteSize = 0;
        mPendingClearQueries = 2;

        DeviceManager.getInstance().requestRomUsage(new VNCommonCallBack<VNRomUsage>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(VNRomUsage usage) {
                if (usage != null && usage.getTotal() != null
                        && usage.getUsed() != null) {
                    mPendingRomOk = true;
                    String used = formatRomSizeKb(usage.getUsed());
                    String total = formatRomSizeKb(usage.getTotal());
                    mPendingRomSummary = getString(R.string.prompter_rom_usage_format,
                            used, total);
                } else {
                    mPendingRomSummary = getString(R.string.prompter_rom_usage_unavailable);
                }
                onClearQueryFinished();
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("getRomUsage onError code=" + code + " msg=" + msg);
                mPendingRomSummary = getString(R.string.prompter_rom_usage_unavailable);
                onClearQueryFinished();
            }
        });

        DeviceManager.getInstance().requestFileList(VN_DIR,
                new VNCommonCallBack<List<VNFile>>() {
                    @Override
                    public void onDelivered() {
                    }

                    @Override
                    public void onSuccess(List<VNFile> list) {
                        boolean has = false;
                        long totalSize = 0;
                        if (list != null) {
                            for (VNFile f : list) {
                                if (f == null) continue;
                                Integer type = f.getType();
                                if (type != null && type != 1) continue;
                                has = true;
                                Integer sz = f.getSize();
                                if (sz != null && sz > 0) {
                                    totalSize += sz;
                                }
                            }
                        }
                        mPendingHasRemoteFiles = has;
                        mPendingRemoteSize = totalSize;
                        onClearQueryFinished();
                    }

                    @Override
                    public void onError(int code, String msg) {
                        LogUtil.i("requestFileList onError code=" + code + " msg=" + msg);
                        // 目录为空/不存在或拉取失败时，按"眼镜上无文件"处理
                        mPendingHasRemoteFiles = false;
                        onClearQueryFinished();
                    }
                });
    }

    private void onClearQueryFinished() {
        mPendingClearQueries--;
        if (mPendingClearQueries > 0) {
            return;
        }
        final String summary = mPendingRomSummary;
        final boolean hasRemote = mPendingHasRemoteFiles;
        final long remoteSize = mPendingRemoteSize;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                mClearLoading = false;
                if (!mPendingRomOk) {
                    ToastUtil.toast(PrompterProSettingsActivity.this,
                            getString(R.string.prompter_rom_usage_unavailable));
                    return;
                }
                showClearRemoteConfirmDialog(summary, hasRemote, remoteSize);
            }
        });
    }

    private void showClearRemoteConfirmDialog(String romSummary, boolean hasRemote, long remoteSize) {
        if (isFinishing()) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setNegativeButton(getString(R.string.btn_cancel), null);
        if (hasRemote) {
            String sizeLine = getString(R.string.prompter_remote_files_size, formatFileSize(remoteSize));
            builder.setMessage(romSummary + "\n" + sizeLine + "\n\n"
                    + getString(R.string.prompter_clear_remote_question))
                    .setPositiveButton(getString(R.string.prompter_btn_delete),
                            new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    clearRemoteFolder();
                                }
                            });
        } else {
            builder.setMessage(romSummary + "\n\n"
                    + getString(R.string.prompter_clear_remote_empty));
        }
        AlertDialog alertDialog = builder.create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void clearRemoteFolder() {
        ToastUtil.toast(this, getString(R.string.prompter_clearing_remote));
        DeviceManager.getInstance().requestClearFolder(VN_DIR,
                new VNCommonCallBack<Void>() {
                    @Override
                    public void onDelivered() {
                    }

                    @Override
                    public void onSuccess(Void unused) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                ToastUtil.toast(PrompterProSettingsActivity.this,
                                        getString(R.string.prompter_clear_remote_success));
                            }
                        });
                    }

                    @Override
                    public void onError(int code, String msg) {
                        LogUtil.i("clearPrompterFolder onError code=" + code
                                + " msg=" + msg);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                ToastUtil.toast(PrompterProSettingsActivity.this,
                                        getString(R.string.prompter_clear_remote_failed));
                            }
                        });
                    }
                });
    }

    private static String formatRomSizeKb(long kb) {
        if (kb <= 0) {
            return "0 MB";
        }
        if (kb >= 1024L * 1024L) {
            return String.format(Locale.getDefault(), "%.2f GB", kb / 1024.0 / 1024.0);
        }
        if (kb >= 1024L) {
            return String.format(Locale.getDefault(), "%d MB", kb / 1024L);
        }
        return String.format(Locale.getDefault(), "%d KB", kb);
    }

    /** VNFile.getSize() 按字节处理：<1KB 用 B，>=1KB 用 KB，>=1MB 用 MB。 */
    private static String formatFileSize(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.getDefault(), "%.2f MB", bytes / 1024.0 / 1024.0);
        }
        if (bytes >= 1024L) {
            return String.format(Locale.getDefault(), "%d KB", bytes / 1024L);
        }
        return String.format(Locale.getDefault(), "%d B", bytes);
    }

    private static int clampInt(int v, int min, int max) {
        return PrompterProUtils.clampInt(v, min, max);
    }

    private void refreshUiFromStorageAndService() {
        int font = PrompterProUtils.getFontLevel();
        int mode = PrompterProUtils.getMode();
        int autoSpeedLevel = PrompterProUtils.getAutoPageSpeedLevel();
        int followLines = PrompterProUtils.getFollowHighlightLines();
        int followPos = PrompterProUtils.getFollowHighlightPosition();
        int followBack = PrompterProUtils.getFollowBackWindowLevel();
        int followFwd = PrompterProUtils.getFollowFwdWindowLevel();
        boolean changed = font != mFontLevel || mode != mMode
                || autoSpeedLevel != mAutoSpeedLevel
                || followLines != mFollowHighlightLines
                || followPos != mFollowHighlightPosition
                || followBack != mFollowBackWindowLevel
                || followFwd != mFollowFwdWindowLevel;
        mFontLevel = font;
        mMode = mode;
        mAutoSpeedLevel = autoSpeedLevel;
        mFollowHighlightLines = followLines;
        mFollowHighlightPosition = followPos;
        mFollowBackWindowLevel = followBack;
        mFollowFwdWindowLevel = followFwd;
        boolean locked = false;
        boolean runtimeConfigChangeInProgress = false;
        PrompterProService s = mService;
        if (mServiceBound && s != null) {
            locked = s.isPrompterInProgress();
            runtimeConfigChangeInProgress = s.isRuntimeConfigChangeInProgress();
        }
        mLocked = locked;
        mRuntimeConfigChangeInProgress = runtimeConfigChangeInProgress;
        if (changed) {
            syncFontSeekbar();
            syncAutoSpeedSeekbar();
            syncAutoSpeedLabels();
            syncModeRadioChecked();
            syncFollowLinesRadioChecked();
            syncFollowPositionRadioChecked();
            syncFollowAlignBackSeekBar();
            syncFollowAlignFwdSeekBar();
        }
        syncFollowAlignTestModeVisibility();
        updateModeSettingsUi();
        applyLockUiState();
    }

    private void syncFontSeekbar() {
        if (mFontSb == null) return;
        if (mFontSb.getProgress() != mFontLevel) {
            mFontSb.setProgress(mFontLevel);
        }
    }

    private void syncModeRadioChecked() {
        if (mModeFollowRb == null || mModeManualRb == null || mModeAutoRb == null) return;
        if (mMode == 0 && !mModeFollowRb.isChecked()) mModeFollowRb.setChecked(true);
        if (mMode == 1 && !mModeManualRb.isChecked()) mModeManualRb.setChecked(true);
        if (mMode == 2 && !mModeAutoRb.isChecked()) mModeAutoRb.setChecked(true);
    }

    private void syncFollowLinesRadioChecked() {
        if (mFollowLines1Rb == null || mFollowLines2Rb == null || mFollowLines3Rb == null) return;
        if (mFollowHighlightLines == 2 && !mFollowLines1Rb.isChecked()) mFollowLines1Rb.setChecked(true);
        if (mFollowHighlightLines == 3 && !mFollowLines2Rb.isChecked()) mFollowLines2Rb.setChecked(true);
        if (mFollowHighlightLines == 4 && !mFollowLines3Rb.isChecked()) mFollowLines3Rb.setChecked(true);
    }

    private void syncFollowPositionRadioChecked() {
        if (mFollowPositionTopRb == null || mFollowPositionCenterRb == null || mFollowPositionBottomRb == null) return;
        if (mFollowHighlightPosition == PrompterProUtils.FOLLOW_POSITION_TOP && !mFollowPositionTopRb.isChecked())
            mFollowPositionTopRb.setChecked(true);
        if (mFollowHighlightPosition == PrompterProUtils.FOLLOW_POSITION_CENTER && !mFollowPositionCenterRb.isChecked())
            mFollowPositionCenterRb.setChecked(true);
        if (mFollowHighlightPosition == PrompterProUtils.FOLLOW_POSITION_BOTTOM && !mFollowPositionBottomRb.isChecked())
            mFollowPositionBottomRb.setChecked(true);
    }

    private void syncFollowAlignBackSeekBar() {
        if (mFollowAlignBackSb == null) return;
        int maxLevel = Math.max(0, PrompterProUtils.getFollowBackWindowLevelCount() - 1);
        if (mFollowAlignBackSb.getMax() != maxLevel) mFollowAlignBackSb.setMax(maxLevel);
        if (mFollowAlignBackSb.getProgress() != mFollowBackWindowLevel) {
            mFollowAlignBackSb.setProgress(mFollowBackWindowLevel);
        }
    }

    private void syncFollowAlignFwdSeekBar() {
        if (mFollowAlignFwdSb == null) return;
        int maxLevel = Math.max(0, PrompterProUtils.getFollowFwdWindowLevelCount() - 1);
        if (mFollowAlignFwdSb.getMax() != maxLevel) mFollowAlignFwdSb.setMax(maxLevel);
        if (mFollowAlignFwdSb.getProgress() != mFollowFwdWindowLevel) {
            mFollowAlignFwdSb.setProgress(mFollowFwdWindowLevel);
        }
    }

    private void syncFollowAlignTestModeVisibility() {
        if (mFollowAlignWindowContainer == null) return;
        boolean show = TestModeGate.isEnabled();
        mFollowAlignWindowContainer.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void syncAutoSpeedSeekbar() {
        if (mAutoSpeedSb == null) return;
        if (mAutoSpeedSb.getProgress() != mAutoSpeedLevel) {
            mAutoSpeedSb.setProgress(mAutoSpeedLevel);
        }
    }

    private void bindAutoSpeedLabels() {
        for (int i = 0; i < mAutoSpeedLabels.length; i++) {
            TextView label = mAutoSpeedLabels[i];
            if (label != null) {
                int cpm = PrompterProUtils.getAutoCharsPerMinuteForLevel(i);
                label.setText(getString(R.string.prompter_auto_speed_label, cpm));
            }
        }
        syncAutoSpeedLabels();
    }

    private void syncAutoSpeedLabels() {
        for (int i = 0; i < mAutoSpeedLabels.length; i++) {
            TextView label = mAutoSpeedLabels[i];
            if (label == null) continue;
            label.setAlpha(i == mAutoSpeedLevel ? 1f : 0.6f);
        }
    }

    private void updateModeSettingsUi() {
        if (mModeAutoSpeedContainer != null) {
            mModeAutoSpeedContainer.setVisibility(mMode == 2 ? View.VISIBLE : View.GONE);
        }
        if (mModeFollowContainer != null) {
            mModeFollowContainer.setVisibility(mMode == 0 ? View.VISIBLE : View.GONE);
        }
        if (mModePlaceholderTv != null) {
            mModePlaceholderTv.setVisibility(mMode == 1 ? View.VISIBLE : View.GONE);
        }
    }

    private void applyLockUiState() {
        boolean fontEnabled = !mRuntimeConfigChangeInProgress;
        boolean modeEnabled = !mRuntimeConfigChangeInProgress;
        boolean autoEnabled = !mRuntimeConfigChangeInProgress && mMode == 2;
        boolean followDisplayEnabled = !mRuntimeConfigChangeInProgress && mMode == 0;
        boolean followAlignEnabled = !mLocked && !mRuntimeConfigChangeInProgress;
        if (mFontSb != null) {
            mFontSb.setEnabled(fontEnabled);
            mFontSb.setAlpha(fontEnabled ? 1f : 0.4f);
        }
        if (mModeFollowRb != null) {
            mModeFollowRb.setEnabled(modeEnabled);
            mModeFollowRb.setAlpha(modeEnabled ? 1f : 0.4f);
        }
        if (mModeManualRb != null) {
            mModeManualRb.setEnabled(modeEnabled);
            mModeManualRb.setAlpha(modeEnabled ? 1f : 0.4f);
        }
        if (mModeAutoRb != null) {
            mModeAutoRb.setEnabled(modeEnabled);
            mModeAutoRb.setAlpha(modeEnabled ? 1f : 0.4f);
        }
        if (mAutoSpeedSb != null) {
            mAutoSpeedSb.setEnabled(autoEnabled);
            mAutoSpeedSb.setAlpha(autoEnabled ? 1f : 0.4f);
        }
        if (mModeAutoSpeedContainer != null) {
            mModeAutoSpeedContainer.setAlpha(mMode == 2 ? (autoEnabled ? 1f : 0.4f) : 1f);
        }
        if (mFollowLines1Rb != null) {
            mFollowLines1Rb.setEnabled(followDisplayEnabled);
            mFollowLines1Rb.setAlpha(followDisplayEnabled ? 1f : 0.4f);
        }
        if (mFollowLines2Rb != null) {
            mFollowLines2Rb.setEnabled(followDisplayEnabled);
            mFollowLines2Rb.setAlpha(followDisplayEnabled ? 1f : 0.4f);
        }
        if (mFollowLines3Rb != null) {
            mFollowLines3Rb.setEnabled(followDisplayEnabled);
            mFollowLines3Rb.setAlpha(followDisplayEnabled ? 1f : 0.4f);
        }
        if (mFollowPositionTopRb != null) {
            mFollowPositionTopRb.setEnabled(followDisplayEnabled);
            mFollowPositionTopRb.setAlpha(followDisplayEnabled ? 1f : 0.4f);
        }
        if (mFollowPositionCenterRb != null) {
            mFollowPositionCenterRb.setEnabled(followDisplayEnabled);
            mFollowPositionCenterRb.setAlpha(followDisplayEnabled ? 1f : 0.4f);
        }
        if (mFollowPositionBottomRb != null) {
            mFollowPositionBottomRb.setEnabled(followDisplayEnabled);
            mFollowPositionBottomRb.setAlpha(followDisplayEnabled ? 1f : 0.4f);
        }
        if (mFollowAlignBackSb != null) {
            mFollowAlignBackSb.setEnabled(followAlignEnabled);
            mFollowAlignBackSb.setAlpha(followAlignEnabled ? 1f : 0.4f);
        }
        if (mFollowAlignBack0Tv != null) {
            mFollowAlignBack0Tv.setAlpha(followAlignEnabled ? 1f : 0.4f);
        }
        if (mFollowAlignBack50Tv != null) {
            mFollowAlignBack50Tv.setAlpha(followAlignEnabled ? 1f : 0.4f);
        }
        if (mFollowAlignBack100Tv != null) {
            mFollowAlignBack100Tv.setAlpha(followAlignEnabled ? 1f : 0.4f);
        }
        if (mFollowAlignFwdSb != null) {
            mFollowAlignFwdSb.setEnabled(followAlignEnabled);
            mFollowAlignFwdSb.setAlpha(followAlignEnabled ? 1f : 0.4f);
        }
        if (mFollowAlignFwd50Tv != null) {
            mFollowAlignFwd50Tv.setAlpha(followAlignEnabled ? 1f : 0.4f);
        }
        if (mFollowAlignFwd100Tv != null) {
            mFollowAlignFwd100Tv.setAlpha(followAlignEnabled ? 1f : 0.4f);
        }
        if (mFollowAlignFwd150Tv != null) {
            mFollowAlignFwd150Tv.setAlpha(followAlignEnabled ? 1f : 0.4f);
        }
        if (mFollowAlignFwd200Tv != null) {
            mFollowAlignFwd200Tv.setAlpha(followAlignEnabled ? 1f : 0.4f);
        }
        if (mFollowAlignFwd250Tv != null) {
            mFollowAlignFwd250Tv.setAlpha(followAlignEnabled ? 1f : 0.4f);
        }
        if (mModeFollowContainer != null) {
            mModeFollowContainer.setAlpha(mMode == 0 ? (followDisplayEnabled ? 1f : 0.4f) : 1f);
        }
    }

    private void notifyServiceFollowConfigChanged() {
        try {
            Intent i = new Intent(PrompterProSettingsActivity.this, PrompterProService.class);
            i.setAction(PrompterProService.ACTION_FOLLOW_CONFIG_CHANGED);
            startService(i);
        } catch (Throwable ignored) {
        }
    }

    private void commitFontLevelChange(int level) {
        int safeLevel = clampInt(level, PrompterProUtils.FONT_LEVEL_MIN, PrompterProUtils.FONT_LEVEL_MAX);
        int appliedLevel = PrompterProUtils.getFontLevel();
        mFontLevel = safeLevel;
        if (safeLevel == appliedLevel) {
            syncFontSeekbar();
            return;
        }
        if (!mLocked) {
            PrompterProUtils.setFontLevel(safeLevel);
            refreshUiFromStorageAndService();
            return;
        }
        startRuntimeConfigChange(new RuntimeConfigChangeInvoker() {
            @Override
            public void invoke(PrompterProService.RuntimeConfigChangeCallback callback) {
                mService.switchFontLevelDuringPrompt(safeLevel, callback);
            }
        }, null);
    }

    private void commitModeChange(int mode) {
        int safeMode = clampInt(mode, 0, 2);
        if (mMode == safeMode) {
            syncModeRadioChecked();
            return;
        }
        mMode = safeMode;
        updateModeSettingsUi();
        applyLockUiState();
        if (!mLocked) {
            PrompterProUtils.setMode(mMode);
            try {
                Intent i = new Intent(PrompterProSettingsActivity.this, PrompterProService.class);
                i.setAction(PrompterProService.ACTION_MODE_CHANGED);
                i.putExtra(PrompterProService.EXTRA_MODE, mMode);
                startService(i);
            } catch (Throwable ignored) {
            }
            refreshUiFromStorageAndService();
            return;
        }
        startRuntimeConfigChange(new RuntimeConfigChangeInvoker() {
            @Override
            public void invoke(PrompterProService.RuntimeConfigChangeCallback callback) {
                mService.switchModeDuringPrompt(safeMode, callback);
            }
        }, null);
    }

    private void commitAutoSpeedLevelChange(int level) {
        int safeLevel = clampInt(level, 0, Math.max(0, PrompterProUtils.getAutoPageSpeedLevelCount() - 1));
        mAutoSpeedLevel = safeLevel;
        syncAutoSpeedSeekbar();
        syncAutoSpeedLabels();
        if (safeLevel == PrompterProUtils.getAutoPageSpeedLevel()) {
            return;
        }
        if (!mLocked) {
            PrompterProUtils.setAutoPageSpeedLevel(safeLevel);
            refreshUiFromStorageAndService();
            return;
        }
        startRuntimeConfigChange(new RuntimeConfigChangeInvoker() {
            @Override
            public void invoke(PrompterProService.RuntimeConfigChangeCallback callback) {
                mService.switchAutoSpeedDuringPrompt(safeLevel, callback);
            }
        }, null);
    }

    private void commitFollowDisplayConfigChange(int lines, int position) {
        int safeLines = clampInt(lines, 2, 4);
        int safePosition = clampInt(position,
                PrompterProUtils.FOLLOW_POSITION_TOP,
                PrompterProUtils.FOLLOW_POSITION_BOTTOM);
        mFollowHighlightLines = safeLines;
        mFollowHighlightPosition = safePosition;
        syncFollowLinesRadioChecked();
        syncFollowPositionRadioChecked();
        if (safeLines == PrompterProUtils.getFollowHighlightLines()
                && safePosition == PrompterProUtils.getFollowHighlightPosition()) {
            return;
        }
        if (!mLocked) {
            PrompterProUtils.setFollowHighlightLines(safeLines);
            PrompterProUtils.setFollowHighlightPosition(safePosition);
            notifyServiceFollowConfigChanged();
            refreshUiFromStorageAndService();
            return;
        }
        startRuntimeConfigChange(new RuntimeConfigChangeInvoker() {
            @Override
            public void invoke(PrompterProService.RuntimeConfigChangeCallback callback) {
                mService.switchFollowDisplayConfigDuringPrompt(safeLines, safePosition, callback);
            }
        }, null);
    }

    private void startRuntimeConfigChange(RuntimeConfigChangeInvoker invoker, Runnable successAction) {
        if (!mServiceBound || mService == null) {
            ToastUtil.toast(this, getString(R.string.prompter_service_not_ready));
            refreshUiFromStorageAndService();
            return;
        }
        mRuntimeConfigChangeInProgress = true;
        applyLockUiState();
        showRuntimeConfigProgressDialog(R.string.prompter_runtime_config_switching);
        invoker.invoke(new PrompterProService.RuntimeConfigChangeCallback() {
            @Override
            public void onSuccess() {
                dismissRuntimeConfigProgressDialog();
                mRuntimeConfigChangeInProgress = false;
                if (successAction != null) {
                    successAction.run();
                }
                refreshUiFromStorageAndService();
            }

            @Override
            public void onError(int code, String msg) {
                dismissRuntimeConfigProgressDialog();
                mRuntimeConfigChangeInProgress = false;
                refreshUiFromStorageAndService();
                ToastUtil.toast(PrompterProSettingsActivity.this,
                        (msg == null || msg.isEmpty()) ? getString(R.string.prompter_runtime_config_switch_failed) : msg);
            }
        });
    }

    private void showRuntimeConfigProgressDialog(int messageResId) {
        if (isFinishing()) {
            return;
        }
        if (mRuntimeConfigProgressDialog == null) {
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.HORIZONTAL);
            int horizontal = dpToPx(24);
            int vertical = dpToPx(20);
            root.setPadding(horizontal, vertical, horizontal, vertical);
            root.setGravity(android.view.Gravity.CENTER_VERTICAL);

            ProgressBar progressBar = new ProgressBar(this);
            LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            progressLp.rightMargin = dpToPx(16);
            root.addView(progressBar, progressLp);

            TextView messageTv = new TextView(this);
            messageTv.setText(messageResId);
            messageTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            messageTv.setTextColor(getColorCompat(R.color.black));
            messageTv.setLayoutParams(new LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f));
            root.addView(messageTv);

            mRuntimeConfigProgressDialog = new AlertDialog.Builder(this)
                    .setView(root)
                    .setCancelable(false)
                    .create();
            mRuntimeConfigProgressDialog.setCanceledOnTouchOutside(false);
        }
        if (!mRuntimeConfigProgressDialog.isShowing()) {
            mRuntimeConfigProgressDialog.show();
            UserPromptHelper.applyDefaultDialogWidth(this, mRuntimeConfigProgressDialog);
        }
    }

    private void dismissRuntimeConfigProgressDialog() {
        if (mRuntimeConfigProgressDialog != null && mRuntimeConfigProgressDialog.isShowing()) {
            mRuntimeConfigProgressDialog.dismiss();
        }
    }

    private int dpToPx(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density + 0.5f);
    }

    private int getColorCompat(int colorResId) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return getColor(colorResId);
        }
        return getResources().getColor(colorResId);
    }
}
