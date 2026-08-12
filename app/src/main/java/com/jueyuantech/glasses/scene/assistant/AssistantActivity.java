package com.jueyuantech.glasses.scene.assistant;

import android.os.Build;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.VenusAppBaseActivity;
import com.jueyuantech.glasses.adapter.ChatAdapter;
import com.jueyuantech.glasses.bean.ChatMessageBean;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.util.ArrayList;
import java.util.List;

public class AssistantActivity extends VenusAppBaseActivity implements View.OnClickListener {
    private final List<ChatMessageBean> messageBeen = new ArrayList<>();
    private ChatAdapter chatAdapter;
    private RecyclerView chatRecyclerView;
    private View recordButton;
    private View recordContainer;
    private View waveLav;
    private ImageView backView;
    private ImageView actionView;
    private TextView titleView;
    private TextView stageView;
    private boolean fullScreenExitRequestedByApp = false;

    private final AssistantSceneStore.UpdateListener sceneUpdateListener = new AssistantSceneStore.UpdateListener() {
        @Override
        public void onSceneUpdate(@NonNull AssistantSceneUpdate update) {
            LogUtil.i("assistant activity onSceneUpdate"
                    + " type=" + update.getType()
                    + " messageCount=" + AssistantSceneStore.getInstance().getSnapshot().getMessages().size());
            runOnUiThread(() -> renderSnapshot(AssistantSceneStore.getInstance().getSnapshot()));
        }
    };

    private final AssistantController.UiListener uiListener = new AssistantController.UiListener() {
        @Override
        public void onUiStateChanged(@NonNull AssistantController.UiState state) {
            LogUtil.i("assistant activity onUiStateChanged"
                    + " stage=" + quote(state.stageText)
                    + " question=" + quote(state.questionText)
                    + " answer=" + quote(state.answerText)
                    + " showWave=" + state.showWave);
            runOnUiThread(() -> applyUiState(state));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LogUtil.i("assistant activity onCreate");
        setContentView(R.layout.activity_assistant);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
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

        recordContainer = findViewById(R.id.mcv_record);
        waveLav = findViewById(R.id.lav_wave);
        recordButton = findViewById(R.id.ib_record);
        if (recordButton != null) {
            recordButton.setOnTouchListener((v, event) -> {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        LogUtil.i("assistant activity record ACTION_DOWN");
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        if (recordContainer != null) {
                            recordContainer.setPressed(true);
                        }
                        AssistantController.getInstance().onRecordPressDown();
                        v.setPressed(true);
                        return true;
                    case MotionEvent.ACTION_UP:
                        LogUtil.i("assistant activity record ACTION_UP");
                        AssistantController.getInstance().onRecordPressUp();
                        if (recordContainer != null) {
                            recordContainer.setPressed(false);
                        }
                        v.setPressed(false);
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        LogUtil.i("assistant activity record ACTION_CANCEL");
                        AssistantController.getInstance().onRecordPressCancel();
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

        renderSnapshot(AssistantSceneStore.getInstance().getSnapshot());
        applyUiState(AssistantController.getInstance().getUiState());
    }

    @Override
    protected void onResume() {
        super.onResume();
        LogUtil.i("assistant activity onResume"
                + " snapshotMode=" + AssistantSceneStore.getInstance().getSnapshot().getPresentationMode()
                + " fullScreenAiActive=" + AssistantSceneStore.getInstance().getSnapshot().isFullScreenAiActive()
                + " messageCount=" + AssistantSceneStore.getInstance().getSnapshot().getMessages().size());
        AssistantSceneStore.getInstance().addUpdateListener(sceneUpdateListener);
        AssistantController.getInstance().addUiListener(uiListener);
        uiListener.onUiStateChanged(AssistantController.getInstance().getUiState());
        AssistantController.getInstance().onAssistantActivityForegroundChanged(true);
    }

    @Override
    protected void onPause() {
        LogUtil.i("assistant activity onPause");
        AssistantController.getInstance().onAssistantActivityForegroundChanged(false);
        AssistantController.getInstance().removeUiListener(uiListener);
        AssistantSceneStore.getInstance().removeUpdateListener(sceneUpdateListener);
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
                    showSetViewFailure(msg);
                    finish();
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
                runOnUiThread(() -> showSetViewFailure(msg));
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
                    showSetViewFailure(msg);
                });
            }
        });
    }

    private void showSetViewFailure(String msg) {
        UserPromptHelper.showSetViewFailure(this, "assistant.activity.setView", -1, msg);
    }

    private void renderSnapshot(@NonNull AssistantSceneSnapshot snapshot) {
        LogUtil.i("assistant activity renderSnapshot"
                + " fullScreenAiActive=" + snapshot.isFullScreenAiActive()
                + " presentation=" + snapshot.getPresentationMode()
                + " messageCount=" + snapshot.getMessages().size());
        messageBeen.clear();
        for (AssistantSceneMessage message : snapshot.getMessages()) {
            ChatMessageBean chatMessage = toChatMessage(message);
            if (chatMessage != null) {
                messageBeen.add(chatMessage);
            }
        }
        chatAdapter.notifyDataSetChanged();
        if (!messageBeen.isEmpty()) {
            chatRecyclerView.scrollToPosition(messageBeen.size() - 1);
        }
    }

    private void applyUiState(@NonNull AssistantController.UiState state) {
        LogUtil.i("assistant activity applyUiState"
                + " stage=" + quote(state.stageText)
                + " showWave=" + state.showWave
                + " recordContainer=" + (recordContainer == null ? "null" : "ok")
                + " waveLav=" + (waveLav == null ? "null" : "ok"));
        if (stageView != null) {
            stageView.setText(state.stageText);
        }
        if (waveLav != null) {
            waveLav.setVisibility(state.showWave ? View.VISIBLE : View.GONE);
        }
        if (recordContainer != null) {
            recordContainer.setVisibility(state.showWave ? View.GONE : View.VISIBLE);
        }
    }

    @NonNull
    private static String quote(String value) {
        if (value == null) {
            return "null";
        }
        return "\"" + value + "\"";
    }

    private void showSettingsDialog() {
        AssistantSettingsFragment fragment = new AssistantSettingsFragment();
        fragment.setListener(new AssistantSettingsFragment.Listener() {
            @Override
            public void onSettingsChanged() {
                AssistantController.getInstance().onAssistantTtsSettingChanged();
            }
        });
        fragment.show(getSupportFragmentManager(), "assistantSettings");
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
}
