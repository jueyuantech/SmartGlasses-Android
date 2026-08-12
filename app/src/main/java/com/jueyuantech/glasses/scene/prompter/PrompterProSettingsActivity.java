package com.jueyuantech.glasses.scene.prompter;

import android.os.Build;
import android.os.Bundle;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.jueyuantech.glasses.R;

public class PrompterProSettingsActivity extends AppCompatActivity implements View.OnClickListener {

    private ImageView mBackIv;
    private ImageView mSettingsIv;
    private SeekBar mFontSb;
    private SeekBar mAutoSpeedSb;
    private RadioGroup mModeRg;
    private RadioButton mModeFollowRb;
    private RadioButton mModeManualRb;
    private RadioButton mModeAutoRb;
    private View mModeAutoSpeedContainer;
    private TextView mModePlaceholderTv;
    private final TextView[] mAutoSpeedLabels = new TextView[5];

    private int mFontLevel = 1;
    private int mMode = 0;
    private int mAutoSpeedLevel = 1;
    private PrompterProService mService;
    private boolean mServiceBound;
    private boolean mLocked;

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

        mBackIv = findViewById(R.id.iv_back);
        mSettingsIv = findViewById(R.id.iv_settings);
        mBackIv.setOnClickListener(this);
        mSettingsIv.setOnClickListener(this);

        mFontSb = findViewById(R.id.sb_font_settings);
        mFontSb.setMax(2);
        mFontSb.setProgress(mFontLevel);
        mFontSb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (mLocked) {
                    seekBar.setProgress(mFontLevel);
                    return;
                }
                int level = clampInt(progress, 0, 2);
                if (mFontLevel == level) return;
                mFontLevel = level;
                PrompterProUtils.setFontLevel(mFontLevel);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (mLocked) {
                    seekBar.setProgress(mFontLevel);
                    return;
                }
                int snapped = clampInt(seekBar.getProgress(), 0, 2);
                if (seekBar.getProgress() != snapped) {
                    seekBar.setProgress(snapped);
                }
            }
        });

        mModeAutoSpeedContainer = findViewById(R.id.ll_mode_auto_speed_settings);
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
                if (mLocked) {
                    seekBar.setProgress(mAutoSpeedLevel);
                    return;
                }
                int level = clampInt(progress, 0, Math.max(0, PrompterProUtils.getAutoPageSpeedLevelCount() - 1));
                if (mAutoSpeedLevel == level) return;
                mAutoSpeedLevel = level;
                PrompterProUtils.setAutoPageSpeedLevel(level);
                syncAutoSpeedLabels();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (mLocked) {
                    seekBar.setProgress(mAutoSpeedLevel);
                    return;
                }
                int snapped = clampInt(seekBar.getProgress(), 0, Math.max(0, PrompterProUtils.getAutoPageSpeedLevelCount() - 1));
                if (seekBar.getProgress() != snapped) {
                    seekBar.setProgress(snapped);
                }
            }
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
                if (mLocked) {
                    syncModeRadioChecked();
                    return;
                }
                int newMode = 0;
                if (checkedId == R.id.rb_mode_manual) newMode = 1;
                if (checkedId == R.id.rb_mode_auto) newMode = 2;
                if (mMode == newMode) return;
                mMode = newMode;
                PrompterProUtils.setMode(mMode);
                updateModeSettingsUi();
                applyLockUiState();
                try {
                    Intent i = new Intent(PrompterProSettingsActivity.this, PrompterProService.class);
                    i.setAction(PrompterProService.ACTION_MODE_CHANGED);
                    i.putExtra(PrompterProService.EXTRA_MODE, mMode);
                    startService(i);
                } catch (Throwable ignored) {
                }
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
    }

    private static int clampInt(int v, int min, int max) {
        return PrompterProUtils.clampInt(v, min, max);
    }

    private void refreshUiFromStorageAndService() {
        int font = PrompterProUtils.getFontLevel();
        int mode = PrompterProUtils.getMode();
        int autoSpeedLevel = PrompterProUtils.getAutoPageSpeedLevel();
        boolean changed = font != mFontLevel || mode != mMode || autoSpeedLevel != mAutoSpeedLevel;
        mFontLevel = font;
        mMode = mode;
        mAutoSpeedLevel = autoSpeedLevel;
        boolean locked = false;
        PrompterProService s = mService;
        if (mServiceBound && s != null) {
            locked = s.isPrompterInProgress();
        }
        mLocked = locked;
        if (changed) {
            syncFontSeekbar();
            syncAutoSpeedSeekbar();
            syncAutoSpeedLabels();
            syncModeRadioChecked();
        }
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
                label.setText(PrompterProUtils.getAutoPageIntervalLabel(i));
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
        if (mModePlaceholderTv != null) {
            mModePlaceholderTv.setVisibility(mMode == 2 ? View.GONE : View.VISIBLE);
        }
    }

    private void applyLockUiState() {
        boolean enabled = !mLocked;
        if (mFontSb != null) {
            mFontSb.setEnabled(enabled);
            mFontSb.setAlpha(enabled ? 1f : 0.4f);
        }
        if (mModeFollowRb != null) {
            mModeFollowRb.setEnabled(enabled);
            mModeFollowRb.setAlpha(enabled ? 1f : 0.4f);
        }
        if (mModeManualRb != null) {
            mModeManualRb.setEnabled(enabled);
            mModeManualRb.setAlpha(enabled ? 1f : 0.4f);
        }
        if (mModeAutoRb != null) {
            mModeAutoRb.setEnabled(enabled);
            mModeAutoRb.setAlpha(enabled ? 1f : 0.4f);
        }
        if (mAutoSpeedSb != null) {
            boolean autoEnabled = enabled && mMode == 2;
            mAutoSpeedSb.setEnabled(autoEnabled);
            mAutoSpeedSb.setAlpha(autoEnabled ? 1f : 0.4f);
        }
        if (mModeAutoSpeedContainer != null) {
            mModeAutoSpeedContainer.setAlpha(mMode == 2 ? (enabled ? 1f : 0.4f) : 1f);
        }
    }
}
