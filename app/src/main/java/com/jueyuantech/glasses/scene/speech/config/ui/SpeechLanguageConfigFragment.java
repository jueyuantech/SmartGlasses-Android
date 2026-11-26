package com.jueyuantech.glasses.scene.speech.config.ui;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;
import com.jueyuantech.glasses.scene.speech.config.SpeechConfigFacade;
import com.jueyuantech.glasses.scene.speech.config.catalog.CapabilityRegistry;
import com.jueyuantech.glasses.scene.speech.config.catalog.LanguageCatalog;
import com.jueyuantech.glasses.scene.speech.config.catalog.LanguageInfo;
import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorCapability;
import com.jueyuantech.glasses.scene.speech.config.catalog.VendorLanguageOption;
import com.jueyuantech.glasses.scene.speech.config.store.SpeechSelectionStore;
import com.jueyuantech.glasses.scene.sttcore.SttSceneValues;

import java.util.ArrayList;
import java.util.List;

public class SpeechLanguageConfigFragment extends BottomSheetDialogFragment implements View.OnClickListener {

    public static final String ARG_OWNER_ID = "arg_owner_id";
    private static final String ARG_SOURCE_LANG_ID = "arg_source_lang_id";

    private String ownerId;
    private boolean isTranslate;
    private String processorId;
    private ProcessorRuntimeConfig config;
    private LanguageCatalog languageCatalog;
    private ProcessorCapability processorCapability;
    @Nullable
    private String externalSourceLangId;
    @Nullable
    private OnExternalSelectionListener externalSelectionListener;

    private ImageView mCloseBtn;
    private LinearLayout llTranscribeSingle;
    private FrameLayout llTranslateDual;
    private ListView lvSourceSingle;
    private ListView lvSourceDual;
    private ListView lvTargetDual;

    private SpeechLanguageOptionAdapter mSourceSingleAdapter;
    private SpeechLanguageOptionAdapter mSourceDualAdapter;
    private SpeechLanguageOptionAdapter mTargetDualAdapter;

    public static SpeechLanguageConfigFragment newInstance(String ownerId) {
        return newInstance(ownerId, null);
    }

    public static SpeechLanguageConfigFragment newInstance(String ownerId, @Nullable String sourceLanguageId) {
        SpeechLanguageConfigFragment fragment = new SpeechLanguageConfigFragment();
        Bundle args = new Bundle();
        args.putString(ARG_OWNER_ID, ownerId);
        args.putString(ARG_SOURCE_LANG_ID, sourceLanguageId);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStyle(STYLE_NORMAL, R.style.FuncConfigDialog);
    }

    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Dialog dialog = super.onCreateDialog(savedInstanceState);

        dialog.setOnShowListener(dialogInterface -> {
            BottomSheetDialog bottomSheetDialog = (BottomSheetDialog) dialog;
            FrameLayout bottomSheet =
                    bottomSheetDialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);

            if (bottomSheet != null) {
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setDraggable(false);
                behavior.setSkipCollapsed(true);
            }
        });

        return dialog;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View rootView = inflater.inflate(R.layout.fragment_speech_language_config, container, false);

        ownerId = getArguments() != null
                ? getArguments().getString(ARG_OWNER_ID, SttSceneValues.OWNER_TRANSCRIBE)
                : SttSceneValues.OWNER_TRANSCRIBE;
        externalSourceLangId = getArguments() != null
                ? getArguments().getString(ARG_SOURCE_LANG_ID)
                : null;
        isTranslate = SttSceneValues.OWNER_TRANSLATE.equals(ownerId);

        llTranscribeSingle = rootView.findViewById(R.id.ll_transcribe_single);
        llTranslateDual = rootView.findViewById(R.id.ll_translate_dual);
        lvSourceSingle = rootView.findViewById(R.id.lv_source_single);
        lvSourceDual = rootView.findViewById(R.id.lv_source_dual);
        lvTargetDual = rootView.findViewById(R.id.lv_target_dual);

        llTranscribeSingle.setVisibility(isTranslate ? View.GONE : View.VISIBLE);
        llTranslateDual.setVisibility(isTranslate ? View.VISIBLE : View.GONE);

        mCloseBtn = rootView.findViewById(R.id.iv_close);
        mCloseBtn.setOnClickListener(this);

        processorId = SpeechSelectionStore.getCurrentProcessorId(ownerId);
        config = SpeechConfigFacade.getInstance(getContext()).resolveProcessorConfig(processorId);
        languageCatalog = CapabilityRegistry.getInstance(getContext()).getLanguageCatalog();
        processorCapability = CapabilityRegistry.findProcessor(getContext(), processorId);

        if (isTranslate) {
            setupTranslateMode();
        } else {
            setupTranscribeMode();
        }

        return rootView;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (mListener != null) {
            mListener.onDestroyView();
        }
    }

    @Override
    public void onClick(View v) {
        if (v.getId() == R.id.iv_close) {
            dismiss();
        }
    }

    private void setupTranscribeMode() {
        String selectedLangId = externalSourceLangId != null
                ? externalSourceLangId
                : config.getSourceLanguageId();
        List<SpeechLanguageOptionAdapter.DisplayItem> sourceItems = buildSourceDisplayItems(selectedLangId);
        mSourceSingleAdapter = new SpeechLanguageOptionAdapter(getContext(), sourceItems);
        lvSourceSingle.setAdapter(mSourceSingleAdapter);

        lvSourceSingle.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                SpeechLanguageOptionAdapter.DisplayItem item = mSourceSingleAdapter.getItem(position);
                mSourceSingleAdapter.setSelectedLangId(item.langId);
                if (externalSelectionListener != null) {
                    externalSelectionListener.onLanguageSelected(item.langId);
                } else {
                    SpeechConfigFacade.getInstance(getContext()).saveSelection(processorId, item.langId, null);
                }
            }
        });
    }

    private void setupTranslateMode() {
        final String currentSourceLangId = config.getSourceLanguageId();
        final String currentTargetLangId = config.getTargetLanguageId();

        List<SpeechLanguageOptionAdapter.DisplayItem> sourceItems = buildSourceDisplayItems(currentSourceLangId);
        mSourceDualAdapter = new SpeechLanguageOptionAdapter(getContext(), sourceItems);
        lvSourceDual.setAdapter(mSourceDualAdapter);

        List<SpeechLanguageOptionAdapter.DisplayItem> targetItems = buildTargetDisplayItems(currentSourceLangId, currentTargetLangId);
        mTargetDualAdapter = new SpeechLanguageOptionAdapter(getContext(), targetItems);
        lvTargetDual.setAdapter(mTargetDualAdapter);

        lvSourceDual.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                SpeechLanguageOptionAdapter.DisplayItem item = mSourceDualAdapter.getItem(position);
                mSourceDualAdapter.setSelectedLangId(item.langId);
                String existingTarget = mTargetDualAdapter.getSelectedLangId();
                SpeechConfigFacade.getInstance(getContext()).saveSelection(processorId, item.langId, existingTarget);
                refreshTargetList(item.langId);
            }
        });

        lvTargetDual.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                SpeechLanguageOptionAdapter.DisplayItem item = mTargetDualAdapter.getItem(position);
                mTargetDualAdapter.setSelectedLangId(item.langId);
                String sourceLangId = mSourceDualAdapter.getSelectedLangId();
                SpeechConfigFacade.getInstance(getContext()).saveSelection(processorId, sourceLangId, item.langId);
            }
        });
    }

    private void refreshTargetList(String sourceLangId) {
        String selectedTargetId = mTargetDualAdapter.getSelectedLangId();
        List<SpeechLanguageOptionAdapter.DisplayItem> newTargetItems = buildTargetDisplayItems(sourceLangId, selectedTargetId);
        mTargetDualAdapter = new SpeechLanguageOptionAdapter(getContext(), newTargetItems);
        lvTargetDual.setAdapter(mTargetDualAdapter);
    }

    private List<SpeechLanguageOptionAdapter.DisplayItem> buildSourceDisplayItems(String selectedLangId) {
        if (processorCapability == null) {
            return new ArrayList<>();
        }
        return buildDisplayItems(processorCapability.getSourceLanguages(), selectedLangId);
    }

    private List<SpeechLanguageOptionAdapter.DisplayItem> buildTargetDisplayItems(String sourceLangId, String selectedLangId) {
        if (processorCapability == null) {
            return new ArrayList<>();
        }
        VendorLanguageOption sourceOption = processorCapability.findSource(sourceLangId);
        if (sourceOption == null) {
            return new ArrayList<>();
        }
        return buildDisplayItems(sourceOption.getTargets(), selectedLangId);
    }

    @NonNull
    private List<SpeechLanguageOptionAdapter.DisplayItem> buildDisplayItems(@NonNull List<VendorLanguageOption> options, String selectedLangId) {
        List<SpeechLanguageOptionAdapter.DisplayItem> result = new ArrayList<>(options.size());
        for (VendorLanguageOption option : options) {
            String langId = option.getLangId();
            LanguageInfo info = languageCatalog.find(langId);
            String titleCn = info != null ? info.getTitle() : langId;
            String displayName = info != null ? info.getDisplayName(getContext()) : null;
            boolean isSelected = langId.equals(selectedLangId);
            result.add(new SpeechLanguageOptionAdapter.DisplayItem(langId, titleCn, displayName, isSelected));
        }
        return result;
    }

    public interface Listener {
        void onDestroyView();
    }

    /** 外部托管偏好时使用：选中语言后回调，Fragment 不再写入默认配置存储。 */
    public interface OnExternalSelectionListener {
        void onLanguageSelected(@NonNull String languageId);
    }

    private Listener mListener;

    public void setListener(Listener listener) {
        mListener = listener;
    }

    public void setExternalSelectionListener(@Nullable OnExternalSelectionListener listener) {
        externalSelectionListener = listener;
    }
}
