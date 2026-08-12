package com.jueyuantech.glasses.stt.woker;

import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSCRIBE;

import android.content.Context;

import com.jueyuantech.glasses.stt.SttCore;
import com.jueyuantech.glasses.util.LogUtil;

import java.util.ArrayList;
import java.util.List;

public class PrompterFollowWorker {
    private static volatile PrompterFollowWorker singleton;

    private final SttCore mCore;
    private final List<WorkerCallback> mCallbacks = new ArrayList<>();

    private PrompterFollowWorker(Context context) {
        mCore = new SttCore(context);
        mCore.setListener(mCoreListener);
    }

    public static void init(Context context) {
        if (singleton == null) {
            synchronized (PrompterFollowWorker.class) {
                if (singleton == null) {
                    singleton = new PrompterFollowWorker(context.getApplicationContext());
                }
            }
        }
    }

    public static PrompterFollowWorker getInstance() {
        if (singleton == null) {
            throw new IllegalStateException("PrompterFollowWorker is not initialized. Call init() before getInstance().");
        }
        return singleton;
    }

    public void addCallback(WorkerCallback callback) {
        synchronized (mCallbacks) {
            if (!mCallbacks.contains(callback)) {
                mCallbacks.add(callback);
            }
        }
    }

    public void removeCallback(WorkerCallback callback) {
        synchronized (mCallbacks) {
            mCallbacks.remove(callback);
        }
    }

    public boolean isBusy() {
        return mCore.isBusy();
    }

    public int getCurState() {
        return mCore.getCurState();
    }

    public void startWork() {
        startWork(STT_FUNC_TRANSCRIBE);
    }

    public void startWork(String func) {
        try {
            SttWorker.getInstance().stopWork();
        } catch (Throwable ignored) {
        }
        LogUtil.i("PrompterFollowWorker startWork " + func);
        mCore.startWork(func);
    }

    public void stopWork() {
        LogUtil.i("PrompterFollowWorker stopWork");
        mCore.stopWork();
    }

    private final SttCore.Listener mCoreListener = new SttCore.Listener() {
        @Override
        public void onStateChanged(int state) {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb == null) continue;
                    if (state == SttCore.STATE_STARTING) {
                        cb.onWorkerStarting();
                    } else if (state == SttCore.STATE_STARTED) {
                        cb.onWorkerStart();
                    } else if (state == SttCore.STATE_STOPPING) {
                        cb.onWorkerStopping();
                    } else if (state == SttCore.STATE_STOPPED) {
                        cb.onWorkerStop();
                    }
                }
            }
        }

        @Override
        public void onInitComplete(String funcType, String engineType, String audioSource) {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) {
                        cb.onWorkerInitComplete(funcType, engineType, audioSource);
                    }
                }
            }
        }

        @Override
        public void onWorkerErr(int code, String cause) {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) {
                        cb.onWorkerErr(code, "", cause);
                    }
                }
            }
        }

        @Override
        public void onEngineStart() {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) cb.onEngineStart();
                }
            }
        }

        @Override
        public void onEngineStop() {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) cb.onEngineStop();
                }
            }
        }

        @Override
        public void onEngineErr(int code, String cause) {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) cb.onEngineErr(code, "", cause);
                }
            }
        }

        @Override
        public void onEngineTick(long time) {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) cb.onEngineTick(time);
                }
            }
        }

        @Override
        public void onRecorderStart(String audioFilePath, String audioFileName) {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) cb.onRecorderStart(audioFilePath, audioFileName);
                }
            }
        }

        @Override
        public void onRecorderStop() {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) cb.onRecorderStop();
                }
            }
        }

        @Override
        public void onRecorderErr(int code, String cause) {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) cb.onRecorderErr(code, "", cause);
                }
            }
        }

        @Override
        public void onSysMessage(int level, String msg) {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) cb.onSysMessage(level, msg);
                }
            }
        }

        @Override
        public void onSttMessage(int updateType, String transcribeStr, String translateStr, boolean isEnd) {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) cb.onSttMessage(updateType, transcribeStr, translateStr, isEnd);
                }
            }
        }

        @Override
        public void onSilenceChanged(boolean silence) {
            synchronized (mCallbacks) {
                for (WorkerCallback cb : mCallbacks) {
                    if (cb != null) cb.onAudioTrackStateChanged(silence);
                }
            }
        }
    };
}

