package com.jueyuantech.glasses.scene.assistant;

import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.VenusAppBaseActivity;
import com.jueyuantech.glasses.adapter.ChatAdapter;
import com.jueyuantech.glasses.bean.ChatMessageBean;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.util.ArrayList;
import java.util.List;

public class AssistantActivity extends VenusAppBaseActivity implements View.OnClickListener {
    public static final int INPUT_MODE_VOICE = Constants.ASSISTANT_INPUT_MODE_VOICE;
    public static final int INPUT_MODE_TEXT = Constants.ASSISTANT_INPUT_MODE_TEXT;
    private static final long TRANSIENT_GREETING_STABLE_ID = Long.MIN_VALUE + 1L;

    private final List<ChatMessageBean> messageBeen = new ArrayList<>();
    private ChatAdapter chatAdapter;
    private RecyclerView chatRecyclerView;
    private View waveLav;
    private View preparingProgressView;

    private ImageView backView;
    private ImageView actionView;
    private TextView titleView;
    private TextView stageView;

    private ImageView toggleInputModeView;
    private FrameLayout voiceInputContainer;
    private LinearLayout textInputContainer;

    private FrameLayout recordContainer;
    private TextView voiceButtonTextView;

    private EditText inputEditText;
    private FrameLayout sendCardView;
    private TextView sendTextView;

    private boolean fullScreenExitRequestedByApp = false;

    private final AssistantSceneStore.UpdateListener sceneUpdateListener = new AssistantSceneStore.UpdateListener() {
        @Override
        public void onSceneUpdate(@NonNull AssistantSceneUpdate update) {
            runOnUiThread(() -> renderSnapshot(AssistantSceneStore.getInstance().getSnapshot()));
        }
    };

    private final AssistantController.UiListener uiListener = new AssistantController.UiListener() {
        @Override
        public void onUiStateChanged(@NonNull AssistantController.UiState state) {
            runOnUiThread(() -> applyUiState(state));
        }
    };

    private final TextWatcher inputTextWatcher = new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            updateSendButtonState();
        }

        @Override
        public void afterTextChanged(Editable s) {
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LogUtil.i("assistant activity onCreate");
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        setContentView(R.layout.activity_assistant);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(ContextCompat.getColor(this, R.color.bg_main_gradient_start));
        }

        backView = findViewById(R.id.iv_back);
        backView.setOnClickListener(this);
        actionView = findViewById(R.id.iv_help);
        actionView.setOnClickListener(this);
        titleView = findViewById(R.id.tv_title);
        titleView.setText(R.string.func_ai);
        stageView = findViewById(R.id.tv_stage);

        chatAdapter = new ChatAdapter(this, messageBeen);
        chatAdapter.setHasStableIds(true);
        chatRecyclerView = findViewById(R.id.rv_chat);
        if (chatRecyclerView.getItemAnimator() instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) chatRecyclerView.getItemAnimator()).setSupportsChangeAnimations(false);
        }
        chatRecyclerView.setLayoutManager(new LinearLayoutManager(this));
        chatRecyclerView.setAdapter(chatAdapter);

        waveLav = findViewById(R.id.lav_wave);
        preparingProgressView = findViewById(R.id.pb_preparing);

        toggleInputModeView = findViewById(R.id.iv_toggle_input_mode);
        toggleInputModeView.setOnClickListener(this);
        voiceInputContainer = findViewById(R.id.fl_voice_input);
        textInputContainer = findViewById(R.id.ll_text_input);

        recordContainer = findViewById(R.id.mcv_record);
        voiceButtonTextView = findViewById(R.id.tv_voice_button_text);
        if (recordContainer != null) {
            recordContainer.setOnTouchListener(this::handleRecordTouch);
        }

        inputEditText = findViewById(R.id.et_input);
        if (inputEditText != null) {
            inputEditText.addTextChangedListener(inputTextWatcher);
            inputEditText.setHorizontallyScrolling(false);
        }
        sendCardView = findViewById(R.id.mcv_send);
        if (sendCardView != null) {
            sendCardView.setOnClickListener(this);
        }
        sendTextView = findViewById(R.id.tv_send_text);

        applyInputMode(false);
        updateSendButtonState();

        renderSnapshot(AssistantSceneStore.getInstance().getSnapshot());
        applyUiState(AssistantController.getInstance().getUiState());
    }

    private int getInputMode() {
        return AssistantController.getInstance().getInputMode();
    }

    @Override
    protected void onResume() {
        super.onResume();
        AssistantSceneStore.getInstance().addUpdateListener(sceneUpdateListener);
        AssistantController.getInstance().addUiListener(uiListener);
        uiListener.onUiStateChanged(AssistantController.getInstance().getUiState());
        AssistantController.getInstance().onAssistantActivityForegroundChanged(true);
    }

    @Override
    protected void onPause() {
        AssistantController.getInstance().onAssistantActivityForegroundChanged(false);
        AssistantController.getInstance().removeUiListener(uiListener);
        AssistantSceneStore.getInstance().removeUpdateListener(sceneUpdateListener);
        hideSoftInput();
        super.onPause();
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.iv_back) {
            LogUtil.i("assistant activity click back");
            requestExitFullScreenAi();
        } else if (id == R.id.iv_help) {
            LogUtil.i("assistant activity click settings");
            showSettingsDialog();
        } else if (id == R.id.iv_toggle_input_mode) {
            LogUtil.i("assistant activity click toggleInputMode");
            onToggleInputModeClicked();
        } else if (id == R.id.mcv_send) {
            LogUtil.i("assistant activity click send");
            onSendClicked();
        }
    }

    @Override
    protected void notifyVenusEnter() {
        LogUtil.i("assistant activity notifyVenusEnter -> setView(AI)");
        DeviceManager.getInstance().requestSetView(VNConstant.View.AI, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                runOnUiThread(() -> AssistantController.getInstance().onFullScreenAiEntered(true));
            }

            @Override
            public void onError(int code, String msg) {
                runOnUiThread(() -> {
                    if (UserPromptHelper.shouldHandleSetViewError()) {
                        showSetViewFailure(code, msg);
                        finish();
                    }
                });
            }
        });
    }

    @Override
    protected void notifyVenusExit() {
        LogUtil.i("assistant activity notifyVenusExit"
                + " fullScreenExitRequestedByApp=" + fullScreenExitRequestedByApp);
        if (fullScreenExitRequestedByApp) {
            return;
        }
        DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                runOnUiThread(() -> AssistantController.getInstance().onFullScreenAiExited());
            }

            @Override
            public void onError(int code, String msg) {
                runOnUiThread(() -> showSetViewFailure(code, msg));
            }
        });
    }

    @Override
    protected void notifyExitFromVenus() {
        LogUtil.i("assistant activity notifyExitFromVenus");
        AssistantController.getInstance().onFullScreenAiExited();
        finish();
    }

    private void requestExitFullScreenAi() {
        LogUtil.i("assistant activity requestExitFullScreenAi");
        fullScreenExitRequestedByApp = true;
        DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                runOnUiThread(() -> {
                    AssistantController.getInstance().onFullScreenAiExited();
                    finish();
                });
            }

            @Override
            public void onError(int code, String msg) {
                runOnUiThread(() -> {
                    fullScreenExitRequestedByApp = false;
                    showSetViewFailure(code, msg);
                });
            }
        });
    }

    private void showSetViewFailure(int code, String msg) {
        UserPromptHelper.showSetViewFailure(this, "assistant.activity.setView", code, msg);
    }

    private void renderSnapshot(@NonNull AssistantSceneSnapshot snapshot) {
        messageBeen.clear();
        ChatMessageBean transientGreeting = buildTransientGreetingMessage();
        boolean skippedStoreGreeting = false;
        if (transientGreeting != null) {
            messageBeen.add(transientGreeting);
        }
        for (AssistantSceneMessage message : snapshot.getMessages()) {
            ChatMessageBean chatMessage = toChatMessage(message);
            if (chatMessage == null) {
                continue;
            }
            // 有 transient greeting 时，跳过 store 里第一条 assistant 消息（同一条 greeting），
            // 避免 transient + store 叠加显示两条。
            if (transientGreeting != null && !skippedStoreGreeting
                    && message.getType() == AssistantSceneMessage.TYPE_ASSISTANT) {
                skippedStoreGreeting = true;
                continue;
            }
            messageBeen.add(chatMessage);
        }
        chatAdapter.notifyDataSetChanged();
        if (!messageBeen.isEmpty()) {
            chatRecyclerView.scrollToPosition(messageBeen.size() - 1);
        }
    }

    private void applyUiState(@NonNull AssistantController.UiState state) {
        int mode = getInputMode();
        boolean showPreparing = state.stage == AssistantController.AssistantStage.PREPARING
                && mode == INPUT_MODE_VOICE;
        String primaryButtonText = AssistantController.getInstance().getPrimaryActionButtonText(state);

        String stageText;
        if (mode == INPUT_MODE_TEXT) {
            stageText = getString(R.string.assistant_hint_text_input);
        } else {
            stageText = state.stageText;
        }
        if (stageView != null) {
            stageView.setText(stageText);
        }

        if (waveLav != null) {
            boolean visible = state.showWave && mode == INPUT_MODE_VOICE && !showPreparing;
            waveLav.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        if (preparingProgressView != null) {
            preparingProgressView.setVisibility(showPreparing ? View.VISIBLE : View.GONE);
        }

        if (voiceButtonTextView != null) {
            voiceButtonTextView.setText(primaryButtonText);
        }

        applyInputMode(false);

        if (toggleInputModeView != null) {
            boolean toggleEnabled = AssistantController.getInstance().shouldShowInputModeToggle()
                    && !state.showWave
                    && !showPreparing;
            toggleInputModeView.setEnabled(toggleEnabled);
            toggleInputModeView.setAlpha(toggleEnabled ? 1.0f : 0.4f);
        }
    }

    private void onToggleInputModeClicked() {
        if (!AssistantController.getInstance().shouldShowInputModeToggle()) {
            return;
        }
        AssistantController.UiState state = AssistantController.getInstance().getUiState();
        if (state.showWave) {
            LogUtil.i("assistant toggleInputMode skipped: recording");
            return;
        }
        int mode = getInputMode();
        int newMode = (mode == INPUT_MODE_VOICE) ? INPUT_MODE_TEXT : INPUT_MODE_VOICE;
        LogUtil.i("assistant toggleInputMode"
                + " old=" + (mode == INPUT_MODE_TEXT ? "TEXT" : "VOICE")
                + " new=" + (newMode == INPUT_MODE_TEXT ? "TEXT" : "VOICE"));
        AssistantController.getInstance().setInputMode(newMode, true);
        applyInputMode(true);
        applyUiState(AssistantController.getInstance().getUiState());
    }

    private void applyInputMode(boolean animate) {
        int mode = getInputMode();
        if (voiceInputContainer != null) {
            voiceInputContainer.setVisibility(mode == INPUT_MODE_VOICE ? View.VISIBLE : View.GONE);
        }
        if (textInputContainer != null) {
            textInputContainer.setVisibility(mode == INPUT_MODE_TEXT ? View.VISIBLE : View.GONE);
        }
        if (toggleInputModeView != null) {
            boolean showToggle = AssistantController.getInstance().shouldShowInputModeToggle();
            toggleInputModeView.setVisibility(showToggle ? View.VISIBLE : View.GONE);
            if (showToggle) {
                int iconRes = mode == INPUT_MODE_VOICE
                        ? R.drawable.baseline_keyboard_24
                        : R.drawable.baseline_mic_24;
                toggleInputModeView.setImageResource(iconRes);
            }
        }
        if (mode == INPUT_MODE_VOICE && inputEditText != null) {
            inputEditText.setText("");
            hideSoftInput();
        }
        if (mode == INPUT_MODE_TEXT) {
            updateSendButtonState();
        }
    }

    private void updateSendButtonState() {
        if (sendTextView == null && sendCardView == null) {
            return;
        }
        boolean enabled = false;
        if (inputEditText != null) {
            String raw = inputEditText.getText() == null ? "" : inputEditText.getText().toString();
            enabled = !TextUtils.isEmpty(raw) && !TextUtils.isEmpty(raw.trim());
        }
        float alpha = enabled ? 1.0f : 0.4f;
        if (sendCardView != null) {
            sendCardView.setEnabled(enabled);
            sendCardView.setAlpha(alpha);
        }
        if (sendTextView != null) {
            sendTextView.setEnabled(enabled);
            sendTextView.setAlpha(alpha);
        }
    }

    private void onSendClicked() {
        if (inputEditText == null) {
            return;
        }
        String raw = inputEditText.getText() == null ? "" : inputEditText.getText().toString();
        String text = raw.trim();
        if (TextUtils.isEmpty(text)) {
            updateSendButtonState();
            return;
        }
        hideSoftInput();
        inputEditText.setText("");
        AssistantController.getInstance().onTextSubmitted(text);
        if (chatRecyclerView != null && !messageBeen.isEmpty()) {
            chatRecyclerView.postDelayed(() -> chatRecyclerView.scrollToPosition(messageBeen.size() - 1), 120);
        }
    }

    private void hideSoftInput() {
        try {
            if (inputEditText != null) {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.hideSoftInputFromWindow(inputEditText.getWindowToken(), 0);
                }
                inputEditText.clearFocus();
            }
        } catch (Throwable t) {
            LogUtil.w("assistant hide soft input failed: " + t);
        }
    }

    private void showSettingsDialog() {
        AssistantSettingsFragment fragment = new AssistantSettingsFragment();
        fragment.setListener(new AssistantSettingsFragment.Listener() {
            @Override
            public void onSettingsChanged() {
                AssistantController.getInstance().onAssistantSettingsChanged();
            }
        });
        fragment.show(getSupportFragmentManager(), "assistantSettings");
    }

    private boolean handleRecordTouch(@NonNull View v, @NonNull MotionEvent event) {
        AssistantController controller = AssistantController.getInstance();
        if (controller.isContinuousVoiceInteractionActive()) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    v.setPressed(true);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (v.isPressed()) {
                        controller.onRecordPressDown();
                    }
                    v.setPressed(false);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_OUTSIDE:
                    v.setPressed(false);
                    return true;
                default:
                    return false;
            }
        }

        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                v.setPressed(true);
                controller.onRecordPressDown();
                return true;
            case MotionEvent.ACTION_UP:
                controller.onRecordPressUp();
                v.setPressed(false);
                return true;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_OUTSIDE:
                controller.onRecordPressCancel();
                v.setPressed(false);
                return true;
            default:
                return false;
        }
    }

    private ChatMessageBean toChatMessage(@NonNull AssistantSceneMessage message) {
        ChatMessageBean bean;
        switch (message.getType()) {
            case AssistantSceneMessage.TYPE_USER:
                bean = new ChatMessageBean(ChatMessageBean.TYPE_SEND, getString(R.string.app_name), "", message.getText());
                break;
            case AssistantSceneMessage.TYPE_ASSISTANT:
                bean = new ChatMessageBean(ChatMessageBean.TYPE_RECEIVED, getString(R.string.app_name), "", message.getText());
                break;
            case AssistantSceneMessage.TYPE_HINT:
            case AssistantSceneMessage.TYPE_SYSTEM:
            default:
                bean = new ChatMessageBean(ChatMessageBean.TYPE_SYSTEM, getString(R.string.app_name), "", message.getText());
                break;
        }
        bean.stableId = message.getStableId();
        return bean;
    }

    private ChatMessageBean buildTransientGreetingMessage() {
        if (getInputMode() != INPUT_MODE_VOICE) {
            return null;
        }
        if (!messageBeen.isEmpty()) {
            return null;
        }
        String greeting = AssistantController.getInstance().getTransientGreetingText();
        if (TextUtils.isEmpty(greeting)) {
            return null;
        }
        ChatMessageBean bean = new ChatMessageBean(ChatMessageBean.TYPE_RECEIVED, getString(R.string.app_name), "", greeting);
        bean.stableId = TRANSIENT_GREETING_STABLE_ID;
        return bean;
    }
}
