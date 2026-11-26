package com.jueyuantech.glasses.scene.minutes;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.device.H6ClientProvider;
import com.jueyuantech.glasses.scene.speech.Speech;
import com.jueyuantech.glasses.scene.speech.SpeechSceneErrorHelper;
import com.jueyuantech.glasses.scene.speech.api.SpeechCallback;
import com.jueyuantech.glasses.scene.speech.api.SpeechSession;
import com.jueyuantech.glasses.scene.speech.capture.AudioChannelDescriptor;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextResult;
import com.jueyuantech.glasses.scene.speech.process.texttotext.TextToTextResult;
import com.jueyuantech.glasses.scene.speech.session.SpeechError;
import com.jueyuantech.glasses.scene.RemoteViewCoordinator;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jytekai.floatair.device.ext.minutes.MinutesExtClient;

import java.io.IOException;
import java.util.List;

public class MinutesService extends Service {
    public static final String ACTION_START = "com.jueyuantech.glasses.action.MINUTES_START";
    public static final String ACTION_STOP = "com.jueyuantech.glasses.action.MINUTES_STOP";

    @Nullable
    // SpeechSession 只负责驱动音频采集，录音状态以 activeRecordId 为准。
    private SpeechSession speechSession;
    @Nullable
    private MinutesRecorder recorder;
    // 当前正在录音的 minutes 记录 id，用来驱动列表高亮和停止链路。
    private long activeRecordId = -1L;
    private boolean errorOccurred;
    @Nullable
    private String pendingErrorMessage;
    private final Handler remoteTickHandler = new Handler(Looper.getMainLooper());
    @Nullable
    private MinutesExtClient minutesExtClient;
    private boolean remoteRecorderViewEntered;
    private int nextRemoteTickSeconds = MinutesConstants.REMOTE_TICK_START_SECONDS;
    private int remoteCommandToken;

    private final MinutesExtClient.Listener minutesClientListener = new MinutesExtClient.Listener() {
    };
    private final Runnable remoteTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!remoteRecorderViewEntered || activeRecordId <= 0L) {
                return;
            }
            int tick = nextRemoteTickSeconds;
            nextRemoteTickSeconds++;
            MinutesStore.getInstance().onTick(activeRecordId, tick);
            MinutesExtClient client = getMinutesExtClient();
            if (client != null) {
                client.sendSetTick(tick, new MinutesLogCallback("setTick", "tick=" + tick));
            }
            remoteTickHandler.postDelayed(this, 1000L);
        }
    };

    @NonNull
    public static Intent createStartIntent(@NonNull Context context) {
        return new Intent(context, MinutesService.class).setAction(ACTION_START);
    }

    @NonNull
    public static Intent createStopIntent(@NonNull Context context) {
        return new Intent(context, MinutesService.class).setAction(ACTION_STOP);
    }

    private static final long OPEN_SPEECH_AFTER_SET_VIEW_DELAY_MS = 800L;

    @Override
    public void onCreate() {
        super.onCreate();
        recorder = new MinutesRecorder(
                this,
                new MinutesRepository(this),
                recordId -> MinutesStore.getInstance().onTranscriptUpdated(recordId)
        );
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            return START_NOT_STICKY;
        }
        if (ACTION_START.equals(intent.getAction())) {
            startRecording();
        } else if (ACTION_STOP.equals(intent.getAction())) {
            stopRecording();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopRemoteTick();
        if (speechSession != null) {
            speechSession.close();
            speechSession = null;
        }
        if (recorder != null) {
            recorder.shutdown();
            recorder = null;
        }
        releaseMinutesExtClient();
        super.onDestroy();
    }

    private void startRecording() {
        if (speechSession != null || activeRecordId > 0L) {
            return;
        }
        if (!MinutesSpeechSpecFactory.isSupported()) {
            MinutesStore.getInstance().onError(getString(R.string.minutes_only_h6));
            stopSelf();
            return;
        }
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            MinutesStore.getInstance().onError(getString(R.string.tips_no_device_connected));
            stopSelf();
            return;
        }
        if (recorder == null) {
            MinutesStore.getInstance().onError(getString(R.string.minutes_record_failed));
            stopSelf();
            return;
        }
        try {
            activeRecordId = recorder.start();
            errorOccurred = false;
            pendingErrorMessage = null;
            MinutesStore.getInstance().onStarting(activeRecordId);
            enterRemoteRecorder(true);
        } catch (IOException e) {
            LogUtil.e("MinutesService startRecording failed: " + e.getMessage());
            activeRecordId = -1L;
            MinutesStore.getInstance().onError(getString(R.string.minutes_record_failed));
            stopSelf();
        }
    }

    private void stopRecording() {
        if (activeRecordId <= 0L) {
            MinutesStore.getInstance().onIdle();
            stopSelf();
            return;
        }
        if (speechSession == null) {
            finishActiveRecord(true);
            return;
        }
        MinutesStore.getInstance().onStopping(activeRecordId);
        SpeechSession session = speechSession;
        speechSession = null;
        session.close();
    }

    private void finishActiveRecord(boolean success) {
        long finishingRecordId = activeRecordId;
        if (recorder != null && finishingRecordId > 0L) {
            recorder.finish(success, () -> notifyFinishCompleted(success));
        } else {
            notifyFinishCompleted(success);
        }
    }

    private void notifyFinishCompleted(boolean success) {
        activeRecordId = -1L;
        if (success) {
            MinutesStore.getInstance().onIdle();
        } else {
            MinutesStore.getInstance().onError(
                    pendingErrorMessage == null ? getString(R.string.minutes_record_failed) : pendingErrorMessage
            );
        }
        pendingErrorMessage = null;
        errorOccurred = false;
        exitRemoteRecorder(this::stopSelf);
    }

    // 会话回调只负责转发采集结果和结束事件，不在这里做业务加工。
    private final SpeechCallback speechCallback = new SpeechCallback() {
        @Override
        public void onSessionStarted(@NonNull String sessionId) {
        }

        @Override
        public void onCaptureReady(@NonNull String sessionId, @NonNull List<AudioChannelDescriptor> channels) {
            if (activeRecordId > 0L) {
                MinutesStore.getInstance().onRecording(activeRecordId);
            }
        }

        @Override
        public void onAudioFrame(@NonNull String sessionId, @NonNull String channelId, @NonNull byte[] pcm) {
            if (recorder != null) {
                recorder.onAudioFrame(channelId, pcm);
            }
        }

        @Override
        public void onAudioToTextResult(@NonNull String sessionId, @NonNull AudioToTextResult result) {
            if (recorder != null) {
                recorder.onTranscribeResult(result.getTranscribedText(), result.isFinal());
            }
        }

        @Override
        public void onTextToTextResult(@NonNull String sessionId, @NonNull TextToTextResult result) {
        }

        @Override
        public void onError(@NonNull String sessionId, @NonNull SpeechError error) {
            LogUtil.e("MinutesService speech error: " + error.getCode() + ", " + error.getMessage());
            errorOccurred = true;
            pendingErrorMessage = getString(R.string.minutes_record_failed);
            int h3NotifId = ("minutes_service_" + sessionId).hashCode();
            SpeechSceneErrorHelper.handleSpeechServiceError(
                    MinutesService.this,
                    getString(R.string.speech_error_scene_minutes),
                    error,
                    false,
                    h3NotifId,
                    null,
                    2000,
                    null
            );
            if (speechSession != null) {
                SpeechSession session = speechSession;
                speechSession = null;
                session.close();
            }
            exitRemoteRecorder(() -> finishActiveRecord(false));
        }

        @Override
        public void onSessionClosed(@NonNull String sessionId) {
            if (errorOccurred) {
                return;
            }
            finishActiveRecord(!errorOccurred);
        }
    };

    private void enterRemoteRecorder() {
        enterRemoteRecorder(false);
    }

    private void enterRemoteRecorder(final boolean openSpeechAfterSetView) {
        if (!shouldControlRemoteRecorder()) {
            if (openSpeechAfterSetView && speechSession == null) {
                speechSession = Speech.service(this).openSession(MinutesSpeechSpecFactory.build(this), speechCallback);
            }
            return;
        }
        MinutesExtClient client = getMinutesExtClient();
        if (client == null) {
            LogUtil.w("MinutesRemote enter skipped because minutes ext client is null");
            if (openSpeechAfterSetView && speechSession == null) {
                speechSession = Speech.service(this).openSession(MinutesSpeechSpecFactory.build(this), speechCallback);
            }
            return;
        }
        final int token = ++remoteCommandToken;
        int currentViewId = RemoteViewCoordinator.getActiveRemoteViewId();
        if (currentViewId == MinutesConstants.REMOTE_VIEW_ID) {
            if (token != remoteCommandToken || activeRecordId <= 0L) {
                return;
            }
            remoteRecorderViewEntered = true;
            sendRemoteRecordingState();
            if (openSpeechAfterSetView && speechSession == null) {
                speechSession = Speech.service(this).openSession(MinutesSpeechSpecFactory.build(this), speechCallback);
            }
            return;
        }
        DeviceManager.getInstance().requestSetView(MinutesConstants.REMOTE_VIEW_ID, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                if (token != remoteCommandToken || activeRecordId <= 0L) {
                    return;
                }
                remoteRecorderViewEntered = true;
                sendRemoteRecordingState();
                if (openSpeechAfterSetView) {
                    remoteTickHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (token == remoteCommandToken && activeRecordId > 0L && speechSession == null) {
                                speechSession = Speech.service(MinutesService.this).openSession(
                                        MinutesSpeechSpecFactory.build(MinutesService.this), speechCallback);
                            }
                        }
                    }, OPEN_SPEECH_AFTER_SET_VIEW_DELAY_MS);
                }
            }

            @Override
            public void onError(int code, String msg) {
                if (token != remoteCommandToken) {
                    return;
                }
                remoteRecorderViewEntered = false;
                LogUtil.w("MinutesRemote setView recorder failed code=" + code + ", msg=" + msg);
                rollbackRecordingAfterSetViewFailed();
            }
        });
    }

    private void rollbackRecordingAfterSetViewFailed() {
        SpeechSession session = speechSession;
        speechSession = null;
        if (session != null) {
            session.close();
        }
        long rollingBackRecordId = activeRecordId;
        activeRecordId = -1L;
        errorOccurred = false;
        pendingErrorMessage = null;
        if (recorder != null && rollingBackRecordId > 0L) {
            recorder.finish(false, () -> {
                MinutesStore.getInstance().onError(getString(R.string.tips_remote_view_switch_failed));
                stopSelf();
            });
        } else {
            MinutesStore.getInstance().onError(getString(R.string.tips_remote_view_switch_failed));
            stopSelf();
        }
    }

    private void sendRemoteRecordingState() {
        MinutesExtClient client = getMinutesExtClient();
        if (client == null || !remoteRecorderViewEntered || activeRecordId <= 0L) {
            return;
        }
        client.sendSetState(MinutesConstants.REMOTE_STATE_RECORDING, new MinutesExtClient.RequestCallback<Object>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(@Nullable Object data) {
                restartRemoteTick();
            }

            @Override
            public void onError(int code, String message) {
                LogUtil.w("MinutesRemote setState start failed code=" + code + ", msg=" + message);
            }
        });
    }

    private void exitRemoteRecorder(@Nullable Runnable completion) {
        stopRemoteTick();
        final int token = ++remoteCommandToken;
        if (!remoteRecorderViewEntered || !shouldControlRemoteRecorder()) {
            remoteRecorderViewEntered = false;
            if (shouldControlRemoteRecorder() && DeviceManager.getInstance().isDeviceConnected()) {
                requestRemoteHome(token, completion);
            } else {
                if (completion != null) {
                    completion.run();
                }
            }
            return;
        }
        MinutesExtClient client = getMinutesExtClient();
        if (client == null) {
            LogUtil.w("MinutesRemote exitRemoteRecorder client null -> requestHome directly");
            requestRemoteHome(token, completion);
            return;
        }
        client.sendSetState(MinutesConstants.REMOTE_STATE_IDLE, new MinutesExtClient.RequestCallback<Object>() {
            private boolean completed;

            private void complete() {
                if (completed || token != remoteCommandToken) {
                    return;
                }
                completed = true;
                requestRemoteHome(token, completion);
            }

            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(@Nullable Object data) {
                complete();
            }

            @Override
            public void onError(int code, String message) {
                LogUtil.w("MinutesRemote setState stop failed code=" + code + ", msg=" + message);
                complete();
            }
        });
    }

    private void requestRemoteHome(int token, @Nullable Runnable completion) {
        if (!shouldControlRemoteRecorder()) {
            if (token == remoteCommandToken) {
                remoteRecorderViewEntered = false;
            }
            if (completion != null) {
                completion.run();
            }
            return;
        }
        DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, new VNCommonCallBack<Void>() {
            private void complete() {
                if (completion != null) {
                    completion.run();
                }
            }

            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                if (token == remoteCommandToken) {
                    remoteRecorderViewEntered = false;
                }
                complete();
            }

            @Override
            public void onError(int code, String msg) {
                if (token == remoteCommandToken) {
                    remoteRecorderViewEntered = false;
                }
                LogUtil.w("MinutesRemote setView home failed code=" + code + ", msg=" + msg);
                complete();
            }
        });
    }

    private void restartRemoteTick() {
        stopRemoteTick();
        nextRemoteTickSeconds = MinutesConstants.REMOTE_TICK_START_SECONDS;
        if (!remoteRecorderViewEntered || activeRecordId <= 0L) {
            return;
        }
        remoteTickHandler.postDelayed(remoteTickRunnable, 1000L);
    }

    private void stopRemoteTick() {
        remoteTickHandler.removeCallbacks(remoteTickRunnable);
    }

    @Nullable
    private MinutesExtClient getMinutesExtClient() {
        if (minutesExtClient != null && minutesExtClient.isRegistered()) {
            return minutesExtClient;
        }
        minutesExtClient = H6ClientProvider.getInstance().getMinutesClient(minutesClientListener);
        return minutesExtClient;
    }

    private void releaseMinutesExtClient() {
        if (minutesExtClient == null) {
            return;
        }
        H6ClientProvider.getInstance().releaseMinutesClient(minutesExtClient);
        minutesExtClient = null;
    }

    private boolean shouldControlRemoteRecorder() {
        return DeviceManager.getInstance().isDeviceConnected()
                && MinutesSpeechSpecFactory.isSupported();
    }

    private static final class MinutesLogCallback implements MinutesExtClient.RequestCallback<Object> {
        @NonNull
        private final String cmd;
        @NonNull
        private final String detail;

        private MinutesLogCallback(@NonNull String cmd, @NonNull String detail) {
            this.cmd = cmd;
            this.detail = detail;
        }

        @Override
        public void onSuccess(@Nullable Object data) {
        }

        @Override
        public void onError(int code, String message) {
            LogUtil.w("MinutesRemote " + cmd + " failed code=" + code + ", msg=" + message + ", " + detail);
        }
    }
}
