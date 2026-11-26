package com.jueyuantech.glasses.scene.assistant;

import android.content.DialogInterface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.airbnb.lottie.LottieAnimationView;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.jueyuantech.glasses.R;
public class AssistantBottomDialogFragment extends BottomSheetDialogFragment {
    private TextView stageTv;
    private TextView questionTv;
    private TextView answerTv;
    private LottieAnimationView waveLav;
    private View preparingProgressView;
    private View recordContainer;
    private View questionContainer;
    private View answerContainer;
    private TextView hintTv;
    private View hintContainer;

    /**
     * 缓存最近一条真实回答（
     * 无输入收尾态下 Controller 会把提示语塞进 UiState.answerText，直接回填会覆盖上一轮回答，
     * 弹窗这里用缓存保留旧回答，提示语改由独立的提示气泡展示；
     */
    @Nullable
    private String lastRealAnswer;

    private final AssistantController.UiListener uiListener = new AssistantController.UiListener() {
        @Override
        public void onUiStateChanged(@NonNull AssistantController.UiState state) {
            if (!isAdded()) {
                return;
            }
            AssistantController controller = AssistantController.getInstance();
            boolean continuousMode = controller.isContinuousVoiceInteractionActive();
            boolean showPreparing = state.stage == AssistantController.AssistantStage.PREPARING;
            if (stageTv != null) {
                stageTv.setText(state.stageText);
            }
            if (questionTv != null) {
                questionTv.setText(state.questionText);
            }
            String displayedAnswer = resolveDisplayedAnswer(state);
            String hintText = resolveHintText(state);
            if (answerTv != null) {
                answerTv.setText(displayedAnswer);
            }
            if (hintTv != null) {
                hintTv.setText(hintText);
            }
            if (waveLav != null) {
                waveLav.setVisibility(state.showWave && !showPreparing && !continuousMode ? View.VISIBLE : View.GONE);
            }
            if (preparingProgressView != null) {
                preparingProgressView.setVisibility(showPreparing ? View.VISIBLE : View.GONE);
            }
            if (recordContainer != null) {
                boolean showRecord = continuousMode || (!state.showWave && !showPreparing);
                recordContainer.setVisibility(showRecord ? View.VISIBLE : View.GONE);
            }
            if (questionContainer != null) {
                boolean showQuestion = state.questionText != null && state.questionText.trim().length() > 0 && !"—".equals(state.questionText);
                questionContainer.setVisibility(showQuestion ? View.VISIBLE : View.GONE);
            }
            if (answerContainer != null) {
                boolean showAnswer = displayedAnswer != null && displayedAnswer.trim().length() > 0 && !"—".equals(displayedAnswer);
                answerContainer.setVisibility(showAnswer ? View.VISIBLE : View.GONE);
            }
            if (hintContainer != null) {
                boolean showHint = hintText != null && hintText.trim().length() > 0 && !"—".equals(hintText);
                hintContainer.setVisibility(showHint ? View.VISIBLE : View.GONE);
            }
        }
    };

    @NonNull
    private String resolveDisplayedAnswer(@NonNull AssistantController.UiState state) {
        if (isNoInputHintAnswer(state)) {
            // 无输入提示态：回答气泡保留上一轮真实回答；空轮没有缓存时回答气泡留空，提示语走提示气泡
            return lastRealAnswer == null ? "" : lastRealAnswer;
        }
        String answerText = state.answerText == null ? "" : state.answerText;
        if (!TextUtils.isEmpty(answerText) && !"—".equals(answerText)) {
            lastRealAnswer = answerText;
        } else {
            lastRealAnswer = null;
        }
        return answerText;
    }

    @NonNull
    private String resolveHintText(@NonNull AssistantController.UiState state) {
        if (!isNoInputHintAnswer(state)) {
            return "";
        }
        return state.answerText == null ? "" : state.answerText;
    }

    private boolean isNoInputHintAnswer(@NonNull AssistantController.UiState state) {
        if (state.stage == AssistantController.AssistantStage.NO_INPUT_CLOSE) {
            return true;
        }
        return state.stage == AssistantController.AssistantStage.READY
                && TextUtils.equals(state.answerText, getString(R.string.assistant_no_input_retry_hint));
    }

    @NonNull
    public static AssistantBottomDialogFragment newInstance() {
        return new AssistantBottomDialogFragment();
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStyle(STYLE_NORMAL, R.style.FuncConfigDialog);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.dialog_voice_assistant, container, false);
        View close = root.findViewById(R.id.iv_close);
        if (close != null) {
            close.setOnClickListener(v -> AssistantController.getInstance().onAssistantClose());
        }
        stageTv = root.findViewById(R.id.tv_stage);
        questionTv = root.findViewById(R.id.tv_question);
        answerTv = root.findViewById(R.id.tv_answer);
        waveLav = root.findViewById(R.id.lav_wave);
        preparingProgressView = root.findViewById(R.id.pb_preparing);
        recordContainer = root.findViewById(R.id.mcv_record);
        questionContainer = root.findViewById(R.id.mcv_question);
        answerContainer = root.findViewById(R.id.mcv_answer);
        hintTv = root.findViewById(R.id.tv_hint);
        hintContainer = root.findViewById(R.id.mcv_hint);
        View record = root.findViewById(R.id.ib_record);
        if (record != null) {
            record.setOnTouchListener((v, event) -> {
                AssistantController controller = AssistantController.getInstance();
                if (controller.isContinuousVoiceInteractionActive()) {
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            if (recordContainer != null) {
                                recordContainer.setPressed(true);
                            }
                            v.setPressed(true);
                            return true;
                        case MotionEvent.ACTION_UP:
                            if (v.isPressed()) {
                                controller.onRecordPressDown();
                            }
                            if (recordContainer != null) {
                                recordContainer.setPressed(false);
                            }
                            v.setPressed(false);
                            return true;
                        case MotionEvent.ACTION_CANCEL:
                        case MotionEvent.ACTION_OUTSIDE:
                            if (recordContainer != null) {
                                recordContainer.setPressed(false);
                            }
                            v.setPressed(false);
                            return true;
                        default:
                            return false;
                    }
                }

                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        if (recordContainer != null) {
                            recordContainer.setPressed(true);
                        }
                        controller.onRecordPressDown();
                        v.setPressed(true);
                        return true;
                    case MotionEvent.ACTION_UP:
                        controller.onRecordPressUp();
                        if (recordContainer != null) {
                            recordContainer.setPressed(false);
                        }
                        v.setPressed(false);
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                    case MotionEvent.ACTION_OUTSIDE:
                        controller.onRecordPressCancel();
                        if (recordContainer != null) {
                            recordContainer.setPressed(false);
                        }
                        v.setPressed(false);
                        return true;
                    default:
                        return false;
                }
            });
        }
        return root;
    }

    @Override
    public void onStart() {
        super.onStart();
        AssistantController controller = AssistantController.getInstance();
        controller.addUiListener(uiListener);
        uiListener.onUiStateChanged(controller.getUiState());
    }

    @Override
    public void onStop() {
        AssistantController.getInstance().removeUiListener(uiListener);
        super.onStop();
    }

    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        AssistantController.getInstance().onAssistantClose();
        super.onCancel(dialog);
    }
}
