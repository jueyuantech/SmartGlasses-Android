package com.jueyuantech.glasses.scene.sttcore;

import static com.jueyuantech.glasses.common.Constants.MIC_DIRECTIONAL_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.MMKV_MIC_DIRECTIONAL_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_SPEECH_TWIN_AUDIO_MODE_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_STT_GLASSES_FONT_LEVEL_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_TEXT_MODE_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_TRANS_SHOW_MODE_KEY;
import static com.jueyuantech.glasses.common.Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO;
import static com.jueyuantech.glasses.common.Constants.STT_GLASSES_FONT_LEVEL_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.TEXT_MODE_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.TRANS_SHOW_MODE_DEFAULT;

import android.app.Dialog;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatSpinner;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.common.TestModeGate;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.speech.config.catalog.CapabilityRegistry;
import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorCapability;
import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorUiNameMapper;
import com.jueyuantech.glasses.scene.speech.config.store.SpeechSelectionStore;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.venussdk.VNTwin;

import java.util.ArrayList;
import java.util.List;

public class SttSettingsFragment extends BottomSheetDialogFragment implements View.OnClickListener {
    private static final float DIALOG_HEIGHT_RATIO = 0.82f;
    private static final int DIALOG_MIN_HEIGHT_DP = 620;
    public static final String ARG_OWNER_ID = "arg_owner_id";

    private ImageView mCloseBtn;
    private TextView mTitleTv;

    private View mSttEngineRow;
    private View mTextModeRow;
    private View mTransShowModeRow;
    private View mCaptureSourceRow;
    private View mMicDirectionalRow;
    private View mGlassesFontSizeRow;
    private AppCompatSpinner mSttEngineSpinner;
    private AppCompatSpinner mTextModeSpinner;
    private AppCompatSpinner mTransShowModeSpinner;
    private AppCompatSpinner mCaptureSourceSpinner;
    private AppCompatSpinner mMicDirectionalSpinner;
    private AppCompatSpinner mGlassesFontSizeSpinner;

    private Listener mListener;
    private String mOwnerId;

    @NonNull
    public static SttSettingsFragment newInstance() {
        return newInstance(SttSceneValues.OWNER_TRANSCRIBE);
    }

    @NonNull
    public static SttSettingsFragment newInstance(@NonNull String ownerId) {
        SttSettingsFragment fragment = new SttSettingsFragment();
        Bundle args = new Bundle();
        args.putString(ARG_OWNER_ID, ownerId);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStyle(STYLE_NORMAL, R.style.FuncConfigDialog);
        Bundle args = getArguments();
        if (args != null) {
            mOwnerId = args.getString(ARG_OWNER_ID, SttSceneValues.OWNER_TRANSCRIBE);
        } else {
            mOwnerId = SttSceneValues.OWNER_TRANSCRIBE;
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View rootView = inflater.inflate(R.layout.fragment_stt_settings, container, false);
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

        mSttEngineRow = rootView.findViewById(R.id.row_stt_engine);
        mTextModeRow = rootView.findViewById(R.id.row_text_mode);
        mTransShowModeRow = rootView.findViewById(R.id.row_trans_show_mode);
        mCaptureSourceRow = rootView.findViewById(R.id.row_capture_source);
        mMicDirectionalRow = rootView.findViewById(R.id.row_mic_directional);
        mGlassesFontSizeRow = rootView.findViewById(R.id.row_glasses_font_size);
        mSttEngineSpinner = mSttEngineRow.findViewById(R.id.spinner_value);
        mTextModeSpinner = mTextModeRow.findViewById(R.id.spinner_value);
        mTransShowModeSpinner = mTransShowModeRow.findViewById(R.id.spinner_value);
        mCaptureSourceSpinner = mCaptureSourceRow.findViewById(R.id.spinner_value);
        mMicDirectionalSpinner = mMicDirectionalRow.findViewById(R.id.spinner_value);
        mGlassesFontSizeSpinner = mGlassesFontSizeRow.findViewById(R.id.spinner_value);

        configureSpinner(mSttEngineSpinner);
        configureSpinner(mTextModeSpinner);
        configureSpinner(mTransShowModeSpinner);
        configureSpinner(mCaptureSourceSpinner);
        configureSpinner(mMicDirectionalSpinner);
        configureSpinner(mGlassesFontSizeSpinner);

        bindRowText(mSttEngineRow, R.string.title_app_settings_stt, R.string.summary_translate_settings_stt);
        bindRowText(mTextModeRow, R.string.title_app_settings_text_mode, R.string.summary_translate_settings_text_mode);
        bindRowText(mTransShowModeRow, R.string.title_app_settings_trans_show_mode, R.string.summary_translate_settings_trans_show_mode);
        bindRowText(mCaptureSourceRow, R.string.title_translate_settings_capture_source, R.string.summary_translate_settings_capture_source);
        bindRowText(mMicDirectionalRow, R.string.title_app_settings_mic_directional, R.string.summary_translate_settings_mic_directional);
        bindRowText(mGlassesFontSizeRow, R.string.title_translate_settings_glasses_font_size, R.string.summary_translate_settings_glasses_font_size);
        bindRowClick(mSttEngineRow, mSttEngineSpinner);
        bindRowClick(mTextModeRow, mTextModeSpinner);
        bindRowClick(mTransShowModeRow, mTransShowModeSpinner);
        bindRowClick(mCaptureSourceRow, mCaptureSourceSpinner);
        bindRowClick(mMicDirectionalRow, mMicDirectionalSpinner);
        bindRowClick(mGlassesFontSizeRow, mGlassesFontSizeSpinner);
    }

    private void bindSettings() {
        boolean translateMode = SttSceneValues.OWNER_TRANSLATE.equals(mOwnerId);
        if (mTitleTv != null) {
            mTitleTv.setText(translateMode ? R.string.title_translate_settings : R.string.title_transcribe_settings);
        }
        updateDebugSettingVisibility();
        mTransShowModeRow.setVisibility(translateMode ? View.VISIBLE : View.GONE);
        bindProcessorSpinner();

        bindIntSpinner(
                mTextModeSpinner,
                buildIntOptions(R.array.text_mode_config_title, R.array.text_mode_config_key),
                readIntSetting(MMKV_TEXT_MODE_KEY, TEXT_MODE_DEFAULT),
                selectedValue -> {
                    MmkvUtil.encode(MMKV_TEXT_MODE_KEY, selectedValue);
                    notifySettingsChanged();
                }
        );

        if (translateMode) {
            bindIntSpinner(
                    mTransShowModeSpinner,
                    buildIntOptions(R.array.trans_show_mode_config_title, R.array.trans_show_mode_config_key),
                    readIntSetting(MMKV_TRANS_SHOW_MODE_KEY, TRANS_SHOW_MODE_DEFAULT),
                    selectedValue -> {
                        MmkvUtil.encode(MMKV_TRANS_SHOW_MODE_KEY, selectedValue);
                        notifySettingsChanged();
                    }
            );
        }

        bindCaptureSourceSpinner();
        bindPickupModeSpinner();
        bindGlassesFontSizeSpinner();
    }

    private void bindProcessorSpinner() {
        String task = SttSceneValues.OWNER_TRANSLATE.equals(mOwnerId) ? "TRANSLATE" : "TRANSCRIBE";
        List<ProcessorCapability> processors = CapabilityRegistry.listProcessorsByTask(requireContext(), task);
        List<StringOption> options = new ArrayList<>();
        for (ProcessorCapability p : processors) {
            String uiName = ProcessorUiNameMapper.getUiName(p.getId());
            options.add(new StringOption(uiName == null ? p.getId() : uiName, p.getId()));
        }
        String currentProcessorId = SpeechSelectionStore.getCurrentProcessorId(mOwnerId);
        bindStringSpinner(
                mSttEngineSpinner,
                options,
                currentProcessorId,
                selectedValue -> {
                    SpeechSelectionStore.setCurrentProcessorId(mOwnerId, selectedValue);
                    notifySettingsChanged();
                }
        );
    }

    private void bindCaptureSourceSpinner() {
        if (isH6Model()) {
            MmkvUtil.encode(Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY, SPEECH_CAPTURE_SOURCE_TWIN_AUDIO);
            mCaptureSourceRow.setVisibility(View.GONE);
            updatePickupModeVisibility(SPEECH_CAPTURE_SOURCE_TWIN_AUDIO);
            return;
        }
        mCaptureSourceRow.setVisibility(View.VISIBLE);
        List<IntOption> options = buildCaptureSourceOptions();
        int currentValue = normalizeCaptureSourceForModel(readIntSetting(
                Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY,
                getDefaultCaptureSourceForModel()
        ));
        MmkvUtil.encode(Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY, currentValue);
        if (!containsIntOption(options, currentValue) && !options.isEmpty()) {
            currentValue = options.get(0).value;
        }

        final int selectedValue = currentValue;
        bindIntSpinner(
                mCaptureSourceSpinner,
                options,
                selectedValue,
                value -> {
                    MmkvUtil.encode(Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY, value);
                    updatePickupModeVisibility(value);
                    bindPickupModeSpinner();
                    notifySettingsChanged();
                }
        );
        updatePickupModeVisibility(selectedValue);
    }

    private void updateDebugSettingVisibility() {
        mSttEngineRow.setVisibility(TestModeGate.isEnabled() ? View.VISIBLE : View.GONE);
    }

    private void bindPickupModeSpinner() {
        int captureSource = normalizeCaptureSourceForModel(readIntSetting(
                Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY,
                getDefaultCaptureSourceForModel()
        ));
        if (isH6Model()) {
            MmkvUtil.encode(MMKV_SPEECH_TWIN_AUDIO_MODE_KEY, VNTwin.AUDIO_MODE_OMNIDIRECTIONAL);
            mMicDirectionalRow.setVisibility(View.GONE);
            return;
        }
        if (!shouldShowPickupModeSetting(captureSource)) {
            mMicDirectionalRow.setVisibility(View.GONE);
            return;
        }

        mMicDirectionalRow.setVisibility(View.VISIBLE);
        List<IntOption> options = new ArrayList<>();
        options.add(new IntOption(getString(R.string.title_app_settings_mic_directional_front), 1));
        options.add(new IntOption(getString(R.string.title_app_settings_mic_directional_omni), 0));
        bindIntSpinner(
                mMicDirectionalSpinner,
                options,
                readIntSetting(MMKV_MIC_DIRECTIONAL_KEY, MIC_DIRECTIONAL_DEFAULT),
                selectedValue -> {
                    MmkvUtil.encode(MMKV_MIC_DIRECTIONAL_KEY, selectedValue);
                    notifySettingsChanged();
                }
        );
    }

    private void bindGlassesFontSizeSpinner() {
        List<IntOption> options = buildIntOptions(
                R.array.glasses_font_size_config_title,
                R.array.glasses_font_size_config_key
        );
        int currentValue = Constants.clampSttGlassesFontLevel(
                readIntSetting(MMKV_STT_GLASSES_FONT_LEVEL_KEY, STT_GLASSES_FONT_LEVEL_DEFAULT)
        );
        MmkvUtil.encode(MMKV_STT_GLASSES_FONT_LEVEL_KEY, currentValue);
        bindIntSpinner(
                mGlassesFontSizeSpinner,
                options,
                currentValue,
                selectedValue -> {
                    int clamped = Constants.clampSttGlassesFontLevel(selectedValue);
                    MmkvUtil.encode(MMKV_STT_GLASSES_FONT_LEVEL_KEY, clamped);
                    notifySettingsChanged();
                }
        );
    }

    private void bindStringSpinner(@NonNull AppCompatSpinner spinner, @NonNull List<StringOption> options,
                                   @Nullable String selectedValue, @NonNull OnStringSelectedListener listener) {
        ArrayAdapter<String> adapter = new StyledSpinnerAdapter(extractStringLabels(options));
        spinner.setOnItemSelectedListener(null);
        spinner.setAdapter(adapter);
        spinner.setSelection(findStringSelection(options, selectedValue), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= options.size()) {
                    return;
                }
                listener.onSelected(options.get(position).value);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private void bindIntSpinner(@NonNull AppCompatSpinner spinner, @NonNull List<IntOption> options,
                                int selectedValue, @NonNull OnIntSelectedListener listener) {
        ArrayAdapter<String> adapter = new StyledSpinnerAdapter(extractIntLabels(options));
        spinner.setOnItemSelectedListener(null);
        spinner.setAdapter(adapter);
        spinner.setSelection(findIntSelection(options, selectedValue), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= options.size()) {
                    return;
                }
                listener.onSelected(options.get(position).value);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private void bindRowClick(@NonNull View row, @NonNull AppCompatSpinner spinner) {
        row.setOnClickListener(v -> {
            updateSpinnerPopupAlignment(spinner);
            spinner.performClick();
        });
    }

    private void configureSpinner(@NonNull AppCompatSpinner spinner) {
        spinner.post(() -> updateSpinnerPopupAlignment(spinner));
    }

    private void updateSpinnerPopupAlignment(@NonNull AppCompatSpinner spinner) {
        int minDropDownWidth = dpToPx(120);
        int arrowRevealOffset = dpToPx(16);
        int anchorWidth = spinner.getWidth();
        if (anchorWidth <= 0) {
            spinner.setDropDownWidth(minDropDownWidth);
            spinner.setDropDownHorizontalOffset(-arrowRevealOffset);
            return;
        }
        int popupWidth = Math.max(minDropDownWidth, anchorWidth);
        spinner.setDropDownWidth(popupWidth);
        spinner.setDropDownHorizontalOffset(anchorWidth - popupWidth - arrowRevealOffset);
    }

    private void bindRowText(@NonNull View row, int titleRes, int summaryRes) {
        TextView titleView = row.findViewById(R.id.tv_title);
        TextView summaryView = row.findViewById(R.id.tv_summary);
        titleView.setText(titleRes);
        summaryView.setText(summaryRes);
    }

    @NonNull
    private List<StringOption> buildStringOptions(int titleArrayRes, int valueArrayRes) {
        String[] titles = getResources().getStringArray(titleArrayRes);
        String[] values = getResources().getStringArray(valueArrayRes);
        List<StringOption> options = new ArrayList<>();
        for (int i = 0; i < titles.length && i < values.length; i++) {
            options.add(new StringOption(titles[i], values[i]));
        }
        return options;
    }

    @NonNull
    private List<IntOption> buildIntOptions(int titleArrayRes, int valueArrayRes) {
        String[] titles = getResources().getStringArray(titleArrayRes);
        int[] values = getResources().getIntArray(valueArrayRes);
        List<IntOption> options = new ArrayList<>();
        for (int i = 0; i < titles.length && i < values.length; i++) {
            options.add(new IntOption(titles[i], values[i]));
        }
        return options;
    }

    @NonNull
    private List<IntOption> buildCaptureSourceOptions() {
        List<IntOption> options = new ArrayList<>();
        options.add(new IntOption(
                getString(R.string.title_app_settings_audio_input_phone),
                Constants.SPEECH_CAPTURE_SOURCE_PHONE
        ));
        options.add(new IntOption(
                getString(R.string.title_app_settings_audio_input_sco),
                getGlassesCaptureSourceForModel()
        ));
        return options;
    }

    private int normalizeCaptureSourceForModel(int captureSource) {
        if (captureSource == Constants.SPEECH_CAPTURE_SOURCE_PHONE) {
            return Constants.SPEECH_CAPTURE_SOURCE_PHONE;
        }
        return getGlassesCaptureSourceForModel();
    }

    private int getGlassesCaptureSourceForModel() {
        return isH6Model() ? SPEECH_CAPTURE_SOURCE_TWIN_AUDIO : Constants.SPEECH_CAPTURE_SOURCE_SCO;
    }

    private int getDefaultCaptureSourceForModel() {
        return getGlassesCaptureSourceForModel();
    }

    private boolean containsIntOption(@NonNull List<IntOption> options, int targetValue) {
        for (IntOption option : options) {
            if (option.value == targetValue) {
                return true;
            }
        }
        return false;
    }

    private int findStringSelection(@NonNull List<StringOption> options, @Nullable String selectedValue) {
        for (int i = 0; i < options.size(); i++) {
            if (equalsNullable(options.get(i).value, selectedValue)) {
                return i;
            }
        }
        return 0;
    }

    private int findIntSelection(@NonNull List<IntOption> options, int selectedValue) {
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).value == selectedValue) {
                return i;
            }
        }
        return 0;
    }

    @NonNull
    private List<String> extractStringLabels(@NonNull List<StringOption> options) {
        List<String> labels = new ArrayList<>();
        for (StringOption option : options) {
            labels.add(option.label);
        }
        return labels;
    }

    @NonNull
    private List<String> extractIntLabels(@NonNull List<IntOption> options) {
        List<String> labels = new ArrayList<>();
        for (IntOption option : options) {
            labels.add(option.label);
        }
        return labels;
    }

    private void updatePickupModeVisibility(int captureSource) {
        mMicDirectionalRow.setVisibility(shouldShowPickupModeSetting(captureSource) ? View.VISIBLE : View.GONE);
    }

    private boolean shouldShowPickupModeSetting(int captureSource) {
        return captureSource == getGlassesCaptureSourceForModel();
    }

    private boolean isH6Model() {
        return DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6;
    }

    private int readIntSetting(@NonNull String key, int defaultValue) {
        return (int) MmkvUtil.decode(key, defaultValue);
    }

    private void notifySettingsChanged() {
        if (mListener != null) {
            mListener.onSettingsChanged();
        }
    }

    private boolean equalsNullable(@Nullable String left, @Nullable String right) {
        if (left == null) {
            return right == null;
        }
        return left.equals(right);
    }

    public interface Listener {
        void onSettingsChanged();
    }

    private interface OnStringSelectedListener {
        void onSelected(String selectedValue);
    }

    private interface OnIntSelectedListener {
        void onSelected(int selectedValue);
    }

    private static final class StringOption {
        private final String label;
        private final String value;

        private StringOption(String label, String value) {
            this.label = label;
            this.value = value;
        }
    }

    private static final class IntOption {
        private final String label;
        private final int value;

        private IntOption(String label, int value) {
            this.label = label;
            this.value = value;
        }
    }

    private final class StyledSpinnerAdapter extends ArrayAdapter<String> {
        private final int horizontalPaddingStart;
        private final int horizontalPaddingEnd;
        private final int valueColor;

        private StyledSpinnerAdapter(@NonNull List<String> items) {
            super(requireContext(), android.R.layout.simple_spinner_item, items);
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            horizontalPaddingStart = dpToPx(6);
            horizontalPaddingEnd = dpToPx(4);
            valueColor = ContextCompat.getColor(requireContext(), R.color.venus_green);
        }

        @NonNull
        @Override
        public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            View view = super.getView(position, convertView, parent);
            applyItemStyle(view, true);
            return view;
        }

        @Override
        public View getDropDownView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            View view = super.getDropDownView(position, convertView, parent);
            applyItemStyle(view, false);
            return view;
        }

        private void applyItemStyle(@NonNull View view, boolean selectedView) {
            if (!(view instanceof TextView)) {
                return;
            }
            TextView textView = (TextView) view;
            textView.setTextColor(valueColor);
            textView.setPadding(horizontalPaddingStart, textView.getPaddingTop(), horizontalPaddingEnd, textView.getPaddingBottom());
            textView.setGravity(selectedView ? (Gravity.END | Gravity.CENTER_VERTICAL) : Gravity.CENTER_VERTICAL);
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
}
