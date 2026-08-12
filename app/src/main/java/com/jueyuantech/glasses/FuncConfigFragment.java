package com.jueyuantech.glasses;

import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSCRIBE;
import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSLATE;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.jueyuantech.glasses.bean.LanguageTag;
import com.jueyuantech.glasses.stt.SttConfigManager;

import java.util.List;

public class FuncConfigFragment extends BottomSheetDialogFragment implements View.OnClickListener {
    public static final String ARG_SHOW_FUNC_SWITCH = "show_func_switch";

    private SttConfigManager mSttConfigManager;
    private String mEngine;
    private String mFunc;
    private boolean mShowFuncSwitch = true;

    private ImageView mCloseBtn;
    private View mFuncSwitchRow;
    private TextView mFuncSttBtn;
    private TextView mFuncTransBtn;

    private ListView mSourceConfigLv;
    private LanguageTagListAdapter mSourceLanTagAdapter;
    private ListView mTargetConfigLv;
    private LanguageTagListAdapter mTargetLanTagAdapter;

    public FuncConfigFragment() {
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            mShowFuncSwitch = getArguments().getBoolean(ARG_SHOW_FUNC_SWITCH, true);
        }
        setStyle(STYLE_NORMAL, R.style.FuncConfigDialog);

        mSttConfigManager = SttConfigManager.getInstance();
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
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        View rootView = inflater.inflate(R.layout.fragment_func_config, container, false);
        mCloseBtn = rootView.findViewById(R.id.iv_close);
        mCloseBtn.setOnClickListener(this);
        mFuncSwitchRow = rootView.findViewById(R.id.ll_func_switch);
        mFuncSttBtn = rootView.findViewById(R.id.tv_func_stt);
        mFuncSttBtn.setOnClickListener(this);
        mFuncTransBtn = rootView.findViewById(R.id.tv_func_trans);
        mFuncTransBtn.setOnClickListener(this);

        mSourceConfigLv = rootView.findViewById(R.id.lv_source_config);
        mTargetConfigLv = rootView.findViewById(R.id.lv_target_config);

        if (!mShowFuncSwitch && mFuncSwitchRow != null) {
            mFuncSwitchRow.setVisibility(View.GONE);
        }

        updateView();
        updateConfigList();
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
        switch (v.getId()) {
            case R.id.iv_close:
                dismiss();
                break;
            case R.id.tv_func_stt:
                setFunc(STT_FUNC_TRANSCRIBE);
                break;
            case R.id.tv_func_trans:
                setFunc(STT_FUNC_TRANSLATE);
                break;
            default:
        }
    }

    private void updateView() {
        mFunc = mSttConfigManager.getFunc();
        if (STT_FUNC_TRANSCRIBE.equals(mFunc)) {
            mFuncSttBtn.setBackgroundResource(R.drawable.bg_func_selected);
            mFuncTransBtn.setBackground(null);

            mSourceConfigLv.setVisibility(View.VISIBLE);
            mTargetConfigLv.setVisibility(View.GONE);
        } else if (STT_FUNC_TRANSLATE.equals(mFunc)) {
            mFuncTransBtn.setBackgroundResource(R.drawable.bg_func_selected);
            mFuncSttBtn.setBackground(null);

            mSourceConfigLv.setVisibility(View.VISIBLE);
            mTargetConfigLv.setVisibility(View.VISIBLE);
        }
    }

    private void updateConfigList() {
        mEngine = mSttConfigManager.getEngine();
        mFunc = mSttConfigManager.getFunc();

        if (STT_FUNC_TRANSCRIBE.equals(mFunc)) {
            List<LanguageTag> sourceTagList = mSttConfigManager.getSourceLanTags(mEngine, mFunc);
            LanguageTag sourceLanTag = mSttConfigManager.getSourceLanTag(mEngine, mFunc);

            mSourceLanTagAdapter = new LanguageTagListAdapter(getContext(), sourceTagList);
            mSourceLanTagAdapter.setSelectedValue(sourceLanTag == null ? "" : sourceLanTag.getTag());
            mSourceConfigLv.setAdapter(mSourceLanTagAdapter);

            mSourceConfigLv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    LanguageTag selectedItem = sourceTagList.get(position);
                    String selectedValue = selectedItem.getTag();
                    mSourceLanTagAdapter.setSelectedValue(selectedValue);

                    mSttConfigManager.setSourceLanTag(mEngine, mFunc, selectedValue);
                }
            });
        } else if (STT_FUNC_TRANSLATE.equals(mFunc)) {
            List<LanguageTag> sourceTagList = mSttConfigManager.getSourceLanTags(mEngine, mFunc);
            LanguageTag sourceLanTag = mSttConfigManager.getSourceLanTag(mEngine, mFunc);
            String sourceLanTagKey = "";
            if (sourceLanTag != null) {
                sourceLanTagKey = sourceLanTag.getTag();
            }

            mSourceLanTagAdapter = new LanguageTagListAdapter(getContext(), sourceTagList);
            mSourceLanTagAdapter.setSelectedValue(sourceLanTagKey);
            mSourceConfigLv.setAdapter(mSourceLanTagAdapter);

            mSourceConfigLv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    LanguageTag selectedItem = sourceTagList.get(position);
                    String selectedValue = selectedItem.getTag();
                    mSourceLanTagAdapter.setSelectedValue(selectedValue);

                    mSttConfigManager.setSourceLanTag(mEngine, mFunc, selectedValue);
                    updateConfigList();
                }
            });

            List<LanguageTag> targetTagList =
                    mSttConfigManager.getTargetLanTags(mEngine, mFunc, sourceLanTagKey);
            LanguageTag targetLanTag =
                    mSttConfigManager.getTargetLanTag(mEngine, mFunc, sourceLanTagKey);

            mTargetLanTagAdapter = new LanguageTagListAdapter(getContext(), targetTagList);
            mTargetLanTagAdapter.setSelectedValue(targetLanTag == null ? "" : targetLanTag.getTag());
            mTargetConfigLv.setAdapter(mTargetLanTagAdapter);

            String finalSourceLanTagKey = sourceLanTagKey;
            mTargetConfigLv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    LanguageTag selectedItem = targetTagList.get(position);
                    String selectedValue = selectedItem.getTag();
                    mTargetLanTagAdapter.setSelectedValue(selectedValue);

                    mSttConfigManager.setTargetLanTag(
                            mEngine,
                            mFunc,
                            finalSourceLanTagKey,
                            selectedValue
                    );
                }
            });
        }
    }

    private void setFunc(String funcName) {
        mFunc = mSttConfigManager.getFunc();
        if (mFunc.equals(funcName)) {
            return;
        }

        if (STT_FUNC_TRANSCRIBE.equals(mFunc)) {
            mSttConfigManager.setFunc(STT_FUNC_TRANSLATE);
        } else if (STT_FUNC_TRANSLATE.equals(mFunc)) {
            mSttConfigManager.setFunc(STT_FUNC_TRANSCRIBE);
        }

        updateView();
        updateConfigList();
    }

    public interface Listener {
        void onDestroyView();
    }

    private Listener mListener;

    public void setListener(Listener listener) {
        mListener = listener;
    }
}
