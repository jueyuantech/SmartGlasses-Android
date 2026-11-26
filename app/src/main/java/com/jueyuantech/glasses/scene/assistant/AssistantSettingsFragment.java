package com.jueyuantech.glasses.scene.assistant;

import static com.jueyuantech.glasses.common.Constants.ASSISTANT_TTS_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.ASSISTANT_TTS_DISABLED;
import static com.jueyuantech.glasses.common.Constants.ASSISTANT_TTS_ENABLED;
import static com.jueyuantech.glasses.common.Constants.ASSISTANT_CONTINUOUS_DIALOG_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.ASSISTANT_CONTINUOUS_DIALOG_ENABLED;
import static com.jueyuantech.glasses.common.Constants.MMKV_ASSISTANT_CONTINUOUS_DIALOG_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_ASSISTANT_TTS_KEY;

import android.app.Dialog;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.util.MmkvUtil;

public class AssistantSettingsFragment extends BottomSheetDialogFragment implements View.OnClickListener {
    private static final float DIALOG_HEIGHT_RATIO = 0.55f;
    private static final int DIALOG_MIN_HEIGHT_DP = 380;

    private ImageView mCloseBtn;
    private TextView mTitleTv;
    private View mContinuousDialogRow;
    private SwitchCompat mContinuousDialogSwitch;
    private View mTtsRow;
    private SwitchCompat mTtsSwitch;

    private Listener mListener;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStyle(STYLE_NORMAL, R.style.FuncConfigDialog);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View rootView = inflater.inflate(R.layout.fragment_assistant_settings, container, false);
        bindViews(rootView);
        return rootView;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Dialog dialog = super.onCreateDialog(savedInstanceState);
        dialog.setOnShowListener(dialogInterface -> {
            BottomSheetDialog bottomSheetDialog = (BottomSheetDialog) dialog;
            FrameLayout bottomSheet = bottomSheetDialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet == null) {
                return;
            }
            int dialogHeight = resolveDialogHeightPx();
            ViewGroup.LayoutParams params = bottomSheet.getLayoutParams();
            params.height = dialogHeight;
            bottomSheet.setLayoutParams(params);

            BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setPeekHeight(dialogHeight);
            behavior.setDraggable(false);
            behavior.setSkipCollapsed(true);
        });
        return dialog;
    }

    @Override
    public void onResume() {
        super.onResume();
        bindSettings();
    }

    @Override
    public void onClick(View v) {
        if (v.getId() == R.id.iv_close) {
            dismiss();
        }
    }

    public void setListener(Listener listener) {
        mListener = listener;
    }

    private void bindViews(@NonNull View rootView) {
        mCloseBtn = rootView.findViewById(R.id.iv_close);
        mCloseBtn.setOnClickListener(this);
        mTitleTv = rootView.findViewById(R.id.tv_settings_title);
        mTitleTv.setText(R.string.title_assistant_settings);

        mContinuousDialogRow = rootView.findViewById(R.id.row_assistant_continuous_dialog);
        mContinuousDialogSwitch = mContinuousDialogRow.findViewById(R.id.switch_value);
        bindRow(
                mContinuousDialogRow,
                R.string.title_assistant_settings_continuous_dialog,
                R.string.summary_assistant_settings_continuous_dialog,
                mContinuousDialogSwitch
        );

        mTtsRow = rootView.findViewById(R.id.row_assistant_tts);
        mTtsSwitch = mTtsRow.findViewById(R.id.switch_value);
        bindRow(
                mTtsRow,
                R.string.title_assistant_settings_tts,
                R.string.summary_assistant_settings_tts,
                mTtsSwitch
        );
    }

    private void bindSettings() {
        boolean continuousDialogEnabled = readContinuousDialogEnabled();
        boolean enabled = readTtsEnabled();

        mContinuousDialogSwitch.setOnCheckedChangeListener(null);
        mContinuousDialogSwitch.setChecked(continuousDialogEnabled);
        mContinuousDialogSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            int value = isChecked ? ASSISTANT_CONTINUOUS_DIALOG_ENABLED : ASSISTANT_CONTINUOUS_DIALOG_DEFAULT;
            MmkvUtil.encode(MMKV_ASSISTANT_CONTINUOUS_DIALOG_KEY, value);
            bindSettings();
            notifySettingsChanged();
        });

        mTtsSwitch.setOnCheckedChangeListener(null);
        mTtsSwitch.setChecked(enabled);
        mTtsSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            int value = isChecked ? ASSISTANT_TTS_ENABLED : ASSISTANT_TTS_DISABLED;
            MmkvUtil.encode(MMKV_ASSISTANT_TTS_KEY, value);
            notifySettingsChanged();
        });
    }

    private void bindRow(@NonNull View row, int titleRes, int summaryRes, @NonNull SwitchCompat switchCompat) {
        TextView titleView = row.findViewById(R.id.tv_title);
        TextView summaryView = row.findViewById(R.id.tv_summary);
        titleView.setText(titleRes);
        summaryView.setText(summaryRes);
        row.setOnClickListener(v -> switchCompat.toggle());
    }

    private boolean readContinuousDialogEnabled() {
        int value = (int) MmkvUtil.decode(MMKV_ASSISTANT_CONTINUOUS_DIALOG_KEY, ASSISTANT_CONTINUOUS_DIALOG_DEFAULT);
        return value == ASSISTANT_CONTINUOUS_DIALOG_ENABLED;
    }

    private boolean readTtsEnabled() {
        int value = (int) MmkvUtil.decode(MMKV_ASSISTANT_TTS_KEY, ASSISTANT_TTS_DEFAULT);
        return value == ASSISTANT_TTS_ENABLED;
    }

    private void notifySettingsChanged() {
        if (mListener != null) {
            mListener.onSettingsChanged();
        }
    }

    private int dpToPx(int valueDp) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                valueDp,
                getResources().getDisplayMetrics()
        );
    }

    private int resolveDialogHeightPx() {
        int screenHeightPx = getResources().getDisplayMetrics().heightPixels;
        int targetHeightPx = (int) (screenHeightPx * DIALOG_HEIGHT_RATIO);
        return Math.max(targetHeightPx, dpToPx(DIALOG_MIN_HEIGHT_DP));
    }

    public interface Listener {
        void onSettingsChanged();
    }
}
