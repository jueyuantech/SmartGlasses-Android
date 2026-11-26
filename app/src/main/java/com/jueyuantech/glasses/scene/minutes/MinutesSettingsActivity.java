package com.jueyuantech.glasses.scene.minutes;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.scene.speech.config.ui.SpeechLanguageConfigFragment;
import com.jueyuantech.glasses.scene.sttcore.SttSceneValues;

public class MinutesSettingsActivity extends AppCompatActivity implements View.OnClickListener {

    private ImageView backIv;
    private TextView titleTv;
    private LinearLayout languageRow;
    private TextView currentLanguageTv;

    private final MinutesStore.Listener storeListener = snapshot -> runOnUiThread(this::refreshLanguageRow);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_minutes_settings);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        backIv = findViewById(R.id.iv_back);
        titleTv = findViewById(R.id.tv_title);
        languageRow = findViewById(R.id.ll_language_select);
        currentLanguageTv = findViewById(R.id.tv_current_language);

        backIv.setOnClickListener(this);
        languageRow.setOnClickListener(this);
        titleTv.setText(R.string.minutes_settings_title);
    }

    @Override
    protected void onResume() {
        super.onResume();
        MinutesStore.getInstance().addListener(storeListener);
        refreshLanguageRow();
    }

    @Override
    protected void onPause() {
        MinutesStore.getInstance().removeListener(storeListener);
        super.onPause();
    }

    @Override
    public void onClick(View v) {
        if (v == null) {
            return;
        }
        int viewId = v.getId();
        if (viewId == R.id.iv_back) {
            onBackPressed();
        } else if (viewId == R.id.ll_language_select) {
            if (isBusyRecording()) {
                return;
            }
            showLanguageDialog();
        }
    }

    private boolean isBusyRecording() {
        MinutesSnapshot snapshot = MinutesStore.getInstance().getSnapshot();
        return snapshot.isStarting() || snapshot.isRecording() || snapshot.isStopping();
    }

    private void refreshLanguageRow() {
        boolean busy = isBusyRecording();
        languageRow.setAlpha(busy ? 0.5f : 1f);
        currentLanguageTv.setText(MinutesLanguageStore.getDisplayTitle(this, null));
    }

    private void showLanguageDialog() {
        String currentLangId = MinutesLanguageStore.getSelectedLanguageId(this);
        SpeechLanguageConfigFragment fragment = SpeechLanguageConfigFragment.newInstance(
                SttSceneValues.OWNER_MINUTES, currentLangId);
        fragment.setExternalSelectionListener(languageId -> {
            MinutesLanguageStore.setSelectedLanguageId(languageId);
            refreshLanguageRow();
        });
        fragment.setListener(() -> refreshLanguageRow());
        fragment.show(getSupportFragmentManager(), "minutesLanguageConfig");
    }
}
