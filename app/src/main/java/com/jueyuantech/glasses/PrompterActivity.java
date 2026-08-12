package com.jueyuantech.glasses;

import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSCRIBE;

import android.app.Activity;
import android.app.Dialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.gson.Gson;
import com.jueyuantech.glasses.bean.PrompterConfig;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.stt.woker.PrompterFollowWorker;
import com.jueyuantech.glasses.stt.woker.WorkerCallback;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.Utils;
import com.jueyuantech.venussdk.IVNFileUploadTask;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNUtils;
import com.jueyuantech.venussdk.bean.FontConfig;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;
import com.jueyuantech.venussdk.bean.VNFile;
import com.jueyuantech.venussdk.bean.VNPrompterPage;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jueyuantech.venussdk.listener.VNFileUploadListener;
import com.jueyuantech.venussdk.listener.VNPrompterListener;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.BackgroundColorSpan;
import android.text.style.UnderlineSpan;
import android.text.Layout;
import android.animation.ValueAnimator;
import android.view.animation.DecelerateInterpolator;

import androidx.core.content.ContextCompat;

public class PrompterActivity extends VenusAppBaseActivity implements View.OnClickListener {

    private static long FILE_SIZE_MAX = 1024 * 30;
    private static final String vnDir = "/jyt_d/apps/prompter";

    private ImageView mBackIv;
    private ImageView mHelpIv;
    private TextView mContentTv;
    private ImageView mNextBtn, mPreBtn;
    private ImageView mFileChooserBtn;
    private ImageView mRemoteListBtn;
    private Button mFollowBtn;

    private AiwaysGestureManager aiwaysGestureManager;
    private View mControlV;

    private File mPrompterDir;
    private File mLocalFile;
    private IVNFileUploadTask vnFileUploadTask;
    private Dialog mRetryDialog;
    private Dialog mUploadDialog;
    private Dialog mRemoteFileListDialog;
    private Dialog mRemoveConfirmDialog;

    // KeepAlive相关
    private Handler mKeepAliveHandler;
    private Runnable mKeepAliveRunnable;
    private static final long KEEP_ALIVE_INTERVAL_MS = 15_000L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_prompter);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mPrompterDir = getExternalFilesDir("VenusPrompter");
        if (!mPrompterDir.exists()) {
            mPrompterDir.mkdirs();
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);
        mHelpIv = findViewById(R.id.iv_help);
        mHelpIv.setOnClickListener(this);

        mContentTv = findViewById(R.id.tv_content);
        mNextBtn = findViewById(R.id.iv_next);
        mNextBtn.setOnClickListener(this);
        mPreBtn = findViewById(R.id.iv_pre);
        mPreBtn.setOnClickListener(this);
        mFileChooserBtn = findViewById(R.id.iv_text);
        mFileChooserBtn.setOnClickListener(this);
        mRemoteListBtn = findViewById(R.id.iv_remote_list);
        mRemoteListBtn.setOnClickListener(this);

        mFollowBtn = findViewById(R.id.btn_follow_toggle);
        mFollowBtn.setOnClickListener(this);
        // 初始状态：未导入文档前不允许开启跟读
        mFollowBtn.setEnabled(false);
        mFollowBtn.setAlpha(0.4f);
        mFollowBtn.setText("请先导入文档");

        aiwaysGestureManager = new AiwaysGestureManager(this, aiwaysGestureListener);
        mControlV = findViewById(R.id.v_control);
        mControlV.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                aiwaysGestureManager.onTouchEvent(event);
                return true;
            }
        });

        loadPrompterConfig();

        initKeepAliveTimer();
    }

    @Override
    protected void onStart() {
        super.onStart();
    }

    @Override
    protected void onResume() {
        super.onResume();

        VNCommon.setPrompterListener(vnPrompterListener);
        updateFollowBtn();

        startKeepAliveTimer();
    }

    @Override
    protected void onPause() {
        super.onPause();

        stopKeepAliveTimer();

        stopFollow();
        dismissAllDialogs();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (mKeepAliveHandler != null) {
            mKeepAliveHandler.removeCallbacksAndMessages(null);
            mKeepAliveHandler = null;
        }
        mKeepAliveRunnable = null;
        dismissAllDialogs();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_pre:
                if (isFollowRunning) {
                    ToastUtil.toast(this, "跟读进行中，无法翻页");
                    return;
                }
                prePage();
                break;
            case R.id.iv_next:
                if (isFollowRunning) {
                    ToastUtil.toast(this, "跟读进行中，无法翻页");
                    return;
                }
                nextPage();
                break;
            case R.id.iv_text:
                chooseFile();
                break;
            case R.id.iv_remote_list:
                fetchRemoteFileList();
                break;
            case R.id.btn_follow_toggle:
                toggleFollow();
                break;
            case R.id.iv_back:
                onBackPressed();
                break;
            case R.id.iv_help:
                showConfigDialog();
                break;
            default:
        }
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (isFollowRunning) {
            // 跟读进行中，禁用滚轮翻页
            return true;
        }
        switch (event.getAction()) {
            case MotionEvent.ACTION_SCROLL:
                if (event.getAxisValue(MotionEvent.AXIS_VSCROLL) < 0.0f) {
                    prePage();
                } else {
                    nextPage();
                }
                return true;
        }
        return super.onGenericMotionEvent(event);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode == Activity.RESULT_OK) {
            Uri uri = data.getData();
            long fileSize = getFileSize(uri);

            if (fileSize > FILE_SIZE_MAX) {
                ToastUtil.toast(PrompterActivity.this,
                        getString(R.string.prompter_file_size_oom, (int) (FILE_SIZE_MAX / 1024L)));
            } else {
                ToastUtil.toast(PrompterActivity.this, getString(R.string.prompter_file_loading));
                new Handler().postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        mLocalFile = saveFileWithConfig(uri);
                        setPrompterFile(mLocalFile);
                    }
                }, 1000);
            }
        }
    }

    @Override
    protected void notifyVenusEnter() {
        DeviceManager.getInstance().requestSetView(VNConstant.View.PROMPTER, null);
    }

    @Override
    protected void notifyVenusExit() {
        DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, null);
    }

    @Override
    protected void notifyExitFromVenus() {
        // do nothing
    }

    private void chooseFile() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("text/plain");//筛选器
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(intent, "选择一个文件"), 1);
    }

    private String loadContentFromFile(File file) {
        try {
            StringBuilder result = new StringBuilder();
            BufferedReader br = new BufferedReader(new FileReader(file));
            String line;
            boolean firstLine = true;
            while ((line = br.readLine()) != null) {
                if (!firstLine) {
                    result.append("\n"); // 使用Unix风格换行符，与saveFileFromUri保持一致
                }
                result.append(line);
                firstLine = false;
            }
            br.close();
            return result.toString();
        } catch (FileNotFoundException e) {
            e.printStackTrace();
            return null;
        } catch (NullPointerException e) {
            e.printStackTrace();
            return null;
        } catch (IOException e) {
            e.printStackTrace();
            return null;
        }
    }

    private String getFileNameFromUri(Uri uri) {
        String fileName = null;
        if (uri.getScheme().equals("content")) {
            try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int displayNameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (displayNameIndex != -1) {
                        fileName = cursor.getString(displayNameIndex);
                    }
                }
            }
        }
        if (null == fileName) {
            fileName = uri.getLastPathSegment();
        }
        return fileName;
    }

    private long getFileSize(Uri uri) {
        long fileSize = 0;
        if (uri.getScheme().equals("content")) {
            Cursor cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null) {
                if (cursor.moveToFirst()) {
                    int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                    if (sizeIndex != -1) {
                        fileSize = cursor.getLong(sizeIndex);
                    }
                }
                cursor.close();
            }
        }
        if (fileSize == 0) {
            File file = new File(uri.getPath());
            if (file.exists()) {
                fileSize = file.length();
            }
        }
        return fileSize;
    }

    private File saveFileFromUri(Uri uri) {
        String fileName = getFileNameFromUri(uri);
        File file = new File(mPrompterDir, fileName);
        InputStream is = null;
        BufferedReader reader = null;
        FileWriter writer = null;

        try {
            is = getContentResolver().openInputStream(uri);
            reader = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            writer = new FileWriter(file);

            String line;
            boolean firstLine = true;
            while ((line = reader.readLine()) != null) {
                if (!firstLine) {
                    writer.write("\n"); // 使用Unix风格换行符
                }
                writer.write(line);
                firstLine = false;
            }
        } catch (FileNotFoundException e) {
            e.printStackTrace();
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
            if (writer != null) {
                try {
                    writer.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
            if (is != null) {
                try {
                    is.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
        return file;
    }

    /**
     * 保存文件但保持原始格式不变（不转换换行符）
     *
     * @param uri 文件URI
     * @return 保存的本地文件
     */
    private File saveFileFromUriPreserveFormat(Uri uri) {
        String fileName = getFileNameFromUri(uri);
        File file = new File(mPrompterDir, fileName);
        InputStream is = null;
        FileOutputStream fos = null;

        try {
            is = getContentResolver().openInputStream(uri);
            fos = new FileOutputStream(file);

            byte[] buffer = new byte[1024];
            int length;
            while ((length = is.read(buffer)) > 0) {
                fos.write(buffer, 0, length);
            }
        } catch (FileNotFoundException e) {
            e.printStackTrace();
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            if (is != null) {
                try {
                    is.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
            if (fos != null) {
                try {
                    fos.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
        return file;
    }

    /**
     * 根据配置选择保存文件的方式
     *
     * @param uri 文件URI
     * @return 保存的本地文件
     */
    private File saveFileWithConfig(Uri uri) {
        if (prompterConfig.isConvertLineBreaks()) {
            return saveFileFromUri(uri);
        } else {
            return saveFileFromUriPreserveFormat(uri);
        }
    }

    private void setPrompterConfig() {
        int contextLines = prompterConfig.isShowContext() ? 1 : 0;
        VNCommon.setPrompterContextLine(contextLines, null);

        FontConfig fontConfig = new FontConfig();
        fontConfig.setWeight(prompterConfig.getFontSize());
        fontConfig.setRowSpace(8);
        fontConfig.setWordSpace(1);
        VNCommon.setFontConfig(VNConstant.View.PROMPTER, fontConfig, null);
    }

    private void setPrompterFile(File file) {

        setPrompterConfig();
        int model = DeviceManager.getInstance().getBoundDeviceModel();
        VNFile vnFile;
        if (Constants.DEVICE_MODEL_H6 == model) {
            vnFile = VNUtils.initVNFile(file, vnDir);
        } else {
            vnFile = VNUtils.initVNFile(file, VNConstant.VNFile.Type.PROMPTER);
        }
        if (vnFile == null) {
            ToastUtil.toast(getApplicationContext(), "init file failed");
            return;
        }

        VNCommon.setPrompterFile(vnFile, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                LogUtil.i("setPrompterFile onDelivered");
            }

            @Override
            public void onSuccess(Void unused) {
                LogUtil.i("setPrompterFile onSuccess");
                setPrompterPage();
                mContentTv.setText(loadContentFromFile(mLocalFile));
                // 加载文档后恢复内容对齐为顶部左对齐
                mContentTv.setGravity(Gravity.TOP | Gravity.START);
                // 初始化跟读对齐器
                String content = loadContentFromFile(mLocalFile);
                if (content != null) {
                    followAligner = new FollowAligner(content);
                }
                // 文档加载成功后允许开启跟读
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        mFollowBtn.setEnabled(true);
                        mFollowBtn.setAlpha(1f);
                        mFollowBtn.setText("开始跟读");
                    }
                });
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("setPrompterFile onError code=" + code + ", msg=" + msg);
                ToastUtil.toast(getApplicationContext(), "onFailed " + msg);
                showUploadDialog(mLocalFile);
            }
        });
    }

    /* ------------------------ 跟读开关与按钮状态 ------------------------ */
    private boolean isFollowRunning = false;

    private void toggleFollow() {
        if (isFollowRunning) {
            stopFollow();
        } else {
            if (mLocalFile == null) {
                ToastUtil.toast(this, "请先导入文档");
                return;
            }
            startFollow();
        }
    }

    private void startFollow() {
        isFollowRunning = true;
        // 在开始跟读时，先在当前可见首行做视觉指示并设定对齐起点
        indicateCurrentPositionOnStart();
        // 统一在开启时添加回调并启动 STT
        PrompterFollowWorker.getInstance().addCallback(workerCallback);
        DeviceManager.getInstance().requestSetView(VNConstant.View.PROMPTER, null);
        new Handler().postDelayed(new Runnable() {
            @Override
            public void run() {
                PrompterFollowWorker.getInstance().startWork(STT_FUNC_TRANSCRIBE);
            }
        }, 500);
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                updateFollowBtn();
            }
        });
    }

    private void stopFollow() {
        if (!isFollowRunning) {
            // 若之前没有开启，也确保移除回调与停止避免遗留
            PrompterFollowWorker.getInstance().stopWork();
            PrompterFollowWorker.getInstance().removeCallback(workerCallback);
            updateFollowBtn();
            return;
        }
        isFollowRunning = false;
        PrompterFollowWorker.getInstance().stopWork();
        PrompterFollowWorker.getInstance().removeCallback(workerCallback);
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                updateFollowBtn();
            }
        });
    }

    private void updateFollowBtn() {
        if (mLocalFile == null) {
            mFollowBtn.setEnabled(false);
            mFollowBtn.setAlpha(0.4f);
            mFollowBtn.setText("请先导入文档");
            return;
        }
        mFollowBtn.setEnabled(true);
        mFollowBtn.setAlpha(1f);
        mFollowBtn.setText(isFollowRunning ? "停止跟读" : "开始跟读");
    }

    // 在点击“开始跟读”时，标记当前视区的首行作为起始位置
    private void indicateCurrentPositionOnStart() {
        if (mContentTv == null) return;
        // 优先从上次停止的高亮位置恢复
        if (lastFollowStart >= 0 && lastFollowEnd > lastFollowStart) {
            applyFollowHighlight(lastFollowStart, lastFollowEnd);
            if (followAligner == null) {
                String content = loadContentFromFile(mLocalFile);
                if (content != null) {
                    followAligner = new FollowAligner(content);
                }
            }
            if (followAligner != null) {
                followAligner.seekToChar(lastFollowStart);
            }
            return;
        }

        // 否则从当前视区首行作为起点
        Layout layout = mContentTv.getLayout();
        if (layout == null) return;
        int firstVisibleLine = layout.getLineForVertical(mContentTv.getScrollY());
        if (firstVisibleLine < 0) firstVisibleLine = 0;
        if (firstVisibleLine >= layout.getLineCount()) firstVisibleLine = Math.max(0, layout.getLineCount() - 1);
        int start = layout.getLineStart(firstVisibleLine);
        int end = layout.getLineEnd(firstVisibleLine);
        if (end <= start) return;
        applyFollowHighlight(start, end);
        if (followAligner == null) {
            String content = loadContentFromFile(mLocalFile);
            if (content != null) {
                followAligner = new FollowAligner(content);
            }
        }
        if (followAligner != null) {
            followAligner.seekToChar(start);
        }
    }

    private void setPrompterPage() {
        VNPrompterPage vnPrompterPage = new VNPrompterPage();
        VNPrompterPage.PreTextBean preTextBean = new VNPrompterPage.PreTextBean();
        preTextBean.setStart(0);
        preTextBean.setEnd(0);
        preTextBean.setContent("");
        VNPrompterPage.CurTextBean curTextBean = new VNPrompterPage.CurTextBean();
        curTextBean.setStart(0);
        curTextBean.setEnd(0);
        curTextBean.setContent("");
        VNPrompterPage.NextTextBean nextTextBean = new VNPrompterPage.NextTextBean();
        nextTextBean.setStart(0);
        nextTextBean.setEnd(0);
        nextTextBean.setContent("");
        vnPrompterPage.setPreText(preTextBean);
        vnPrompterPage.setCurText(curTextBean);
        vnPrompterPage.setNextText(nextTextBean);
        vnPrompterPage.setCurrent(1);
        VNCommon.setPrompterPage(vnPrompterPage, null);
    }

    private void uploadFile() {
        vnFileUploadTask = VNCommon.createFileTransferTask();
        VNFileUploadListener listener = new VNFileUploadListener() {
            @Override
            public void onError(int i, String s) {
                LogUtil.i("i " + i + " s " + s);
                showRetryDialog();
            }

            @Override
            public void onComplete() {
                dismissProgressDialog();
                ToastUtil.toast(PrompterActivity.this, "Finish");
                setPrompterFile(mLocalFile);
            }

            @Override
            public void onProgress(int cur, int total) {
                LogUtil.i(cur + "/" + total);
                showProgressDialog(cur + "/" + total);
            }
        };

        int model = DeviceManager.getInstance().getBoundDeviceModel();
        if (Constants.DEVICE_MODEL_H6 == model) {
            vnFileUploadTask.init(mLocalFile, vnDir, listener);
        } else {
            vnFileUploadTask.init(mLocalFile, VNConstant.VNFile.Type.PROMPTER, listener);
        }

        boolean binaryUploadSupport = false;
        try {
            if (Constants.DEVICE_MODEL_H3 == DeviceManager.getInstance().getBoundDeviceModel()) {
                VNDeviceInfo vnDeviceInfo = DeviceManager.getInstance().getDeviceInfo();
                if (Integer.parseInt(vnDeviceInfo.getFwVer()) >= 13535) {
                    binaryUploadSupport = true;
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        if (binaryUploadSupport) {
            vnFileUploadTask.start(1);
        } else {
            vnFileUploadTask.start();
        }
    }

    private void fetchRemoteFileList() {
        showProgressDialog("Loading...");

        VNCommonCallBack<List<VNFile>> cb = new VNCommonCallBack<List<VNFile>>() {
            @Override
            public void onDelivered() {
                LogUtil.i("getFileList onDelivered");
            }

            @Override
            public void onSuccess(List<VNFile> fileList) {
                dismissProgressDialog();
                showRemoteFileListDialog(fileList);
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("getFileList onError code=" + code + ", msg=" + msg);
                dismissProgressDialog();
                ToastUtil.toast(PrompterActivity.this, "Failed " + msg);
            }
        };

        int model = DeviceManager.getInstance().getBoundDeviceModel();
        if (Constants.DEVICE_MODEL_H6 == model) {
            DeviceManager.getInstance().requestFileList(vnDir, cb);
        } else {
            DeviceManager.getInstance().requestFileList(VNConstant.VNFile.Type.PROMPTER, cb);
        }
    }

    private void showRemoteFileListDialog(List<VNFile> fileList) {
        if (fileList == null || fileList.isEmpty()) {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            dismissDialog(mRemoteFileListDialog);
            mRemoteFileListDialog = new AlertDialog.Builder(this)
                    .setTitle("设备文件(0): " + vnDir)
                    .setNegativeButton(R.string.btn_cancel, null)
                    .create();
            mRemoteFileListDialog.show();
            return;
        }

        RecyclerView recyclerView = new RecyclerView(this);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        int padding = (int) (getResources().getDisplayMetrics().density * 8);
        recyclerView.setPadding(padding, padding, padding, padding);
        recyclerView.setClipToPadding(false);
        recyclerView.setAdapter(new RemoteFileAdapter(new ArrayList<>(fileList)));

        if (isFinishing() || isDestroyed()) {
            return;
        }
        dismissDialog(mRemoteFileListDialog);
        mRemoteFileListDialog = new AlertDialog.Builder(this)
                .setTitle("设备文件(" + fileList.size() + "): " + vnDir)
                .setView(recyclerView)
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        mRemoteFileListDialog.show();
    }

    private class RemoteFileAdapter extends RecyclerView.Adapter<RemoteFileAdapter.RemoteFileViewHolder> {
        private final List<VNFile> items;

        RemoteFileAdapter(List<VNFile> items) {
            this.items = items;
        }

        @Override
        public RemoteFileViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_gallery_file, parent, false);
            int iconSize = (int) (parent.getResources().getDisplayMetrics().density * 40);
            int iconPadding = (int) (parent.getResources().getDisplayMetrics().density * 4);
            int iconMarginEnd = (int) (parent.getResources().getDisplayMetrics().density * 2);
            int extraEndPadding = iconSize + iconMarginEnd;

            int paddingStart = view.getPaddingStart();
            int paddingTop = view.getPaddingTop();
            int paddingBottom = view.getPaddingBottom();
            int paddingEnd = view.getPaddingEnd();
            view.setPaddingRelative(paddingStart, paddingTop, paddingEnd + extraEndPadding, paddingBottom);

            ImageView deleteIv = new ImageView(parent.getContext());
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(iconSize, iconSize);
            lp.addRule(RelativeLayout.ALIGN_PARENT_END);
            lp.addRule(RelativeLayout.CENTER_VERTICAL);
            lp.setMarginEnd(iconMarginEnd);
            deleteIv.setLayoutParams(lp);
            deleteIv.setPadding(iconPadding, iconPadding, iconPadding, iconPadding);
            deleteIv.setImageResource(R.drawable.baseline_delete_forever_24);
            deleteIv.setClickable(true);
            deleteIv.setFocusable(true);

            if (view instanceof RelativeLayout) {
                ((RelativeLayout) view).addView(deleteIv);
            }

            return new RemoteFileViewHolder(view, deleteIv);
        }

        @Override
        public void onBindViewHolder(RemoteFileViewHolder holder, int position) {
            VNFile vnFile = items.get(position);

            String fileName = vnFile != null && vnFile.getName() != null ? vnFile.getName() : "Unknown";
            holder.fileNameText.setText(fileName);

            Long crc32 = vnFile != null ? vnFile.getCrc32() : null;
            holder.crcText.setText("CRC32: " + (crc32 != null ? crc32 : "null"));

            long fileSize = 0;
            if (vnFile != null && vnFile.getSize() != null) {
                fileSize = vnFile.getSize();
            }
            holder.fileSizeText.setText("大小: " + Utils.formatFileSize(fileSize) + " (" + fileSize + " bytes)");
            holder.thumbnailImage.setImageResource(R.drawable.baseline_text_snippet_24);
            holder.deleteImage.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int adapterPosition = holder.getAdapterPosition();
                    if (adapterPosition == RecyclerView.NO_POSITION) {
                        return;
                    }
                    final VNFile cur = items.get(adapterPosition);
                    showRemoveConfirmDialog(cur, new Runnable() {
                        @Override
                        public void run() {
                            int idx = items.indexOf(cur);
                            if (idx >= 0) {
                                items.remove(idx);
                                notifyItemRemoved(idx);
                            } else {
                                notifyDataSetChanged();
                            }
                        }
                    });
                }
            });
        }

        @Override
        public int getItemCount() {
            return items != null ? items.size() : 0;
        }

        class RemoteFileViewHolder extends RecyclerView.ViewHolder {
            ImageView thumbnailImage;
            TextView fileNameText;
            TextView crcText;
            TextView fileSizeText;
            ImageView deleteImage;

            RemoteFileViewHolder(View itemView, ImageView deleteImage) {
                super(itemView);
                thumbnailImage = itemView.findViewById(R.id.iv_thumbnail);
                fileNameText = itemView.findViewById(R.id.tv_file_name);
                crcText = itemView.findViewById(R.id.tv_crc);
                fileSizeText = itemView.findViewById(R.id.tv_file_size);
                this.deleteImage = deleteImage;
            }
        }
    }

    private void showRemoveConfirmDialog(VNFile vnFile, Runnable onRemoved) {
        if (vnFile == null || vnFile.getName() == null) {
            ToastUtil.toast(getApplicationContext(), "无法定位设备文件");
            return;
        }

        if (isFinishing() || isDestroyed()) {
            return;
        }
        dismissDialog(mRemoveConfirmDialog);
        mRemoveConfirmDialog = new AlertDialog.Builder(this)
                .setTitle("删除文件")
                .setMessage(vnFile.getName())
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        onRemoveDeviceFile(vnFile, onRemoved);
                    }
                })
                .create();
        mRemoveConfirmDialog.show();
    }

    private void onRemoveDeviceFile(VNFile vnFile, Runnable onRemoved) {
        showProgressDialog("Removing...");
        DeviceManager.getInstance().requestRemoveFile(vnFile, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                LogUtil.i("removeFile onDelivered");
            }

            @Override
            public void onSuccess(Void unused) {
                dismissProgressDialog();
                ToastUtil.toast(getApplicationContext(), "已从设备移除: " + vnFile.getName());
                if (onRemoved != null) {
                    onRemoved.run();
                }
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("removeFile onError code=" + code + ", msg=" + msg);
                dismissProgressDialog();
                ToastUtil.toast(getApplicationContext(), "移除失败: " + vnFile.getName() + " " + msg);
            }
        });
    }

    private void dismissAllDialogs() {
        dismissProgressDialog();
        dismissDialog(mRetryDialog);
        dismissDialog(mUploadDialog);
        dismissDialog(mRemoteFileListDialog);
        dismissDialog(mRemoveConfirmDialog);
        mRetryDialog = null;
        mUploadDialog = null;
        mRemoteFileListDialog = null;
        mRemoveConfirmDialog = null;
    }

    private void dismissDialog(Dialog dialog) {
        try {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Exception ignored) {
        }
    }


    private ProgressDialog mProgressDialog;

    private void showProgressDialog(String message) {
        if (null == mProgressDialog) {
            mProgressDialog = new ProgressDialog(this);
            mProgressDialog.setProgressStyle(ProgressDialog.STYLE_SPINNER);
        }

        mProgressDialog.setMessage(message);
        if (!mProgressDialog.isShowing()) {
            mProgressDialog.show();

            WindowManager.LayoutParams lp = mProgressDialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8; // 宽度，可根据屏幕宽度进行计算
            lp.gravity = Gravity.CENTER;
            mProgressDialog.getWindow().setAttributes(lp);
        }
    }

    private void dismissProgressDialog() {
        if (null != mProgressDialog && mProgressDialog.isShowing()) {
            mProgressDialog.dismiss();
        }
    }

    private void showRetryDialog() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                dismissDialog(mRetryDialog);
                AlertDialog.Builder builder = new AlertDialog.Builder(PrompterActivity.this);
                builder.setMessage("Failed, retry?");
                builder.setNegativeButton(R.string.btn_cancel, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dismissProgressDialog();
                    }
                });
                builder.setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (null != vnFileUploadTask) {
                            vnFileUploadTask.retry();
                        }
                    }
                });

                mRetryDialog = builder.create();
                mRetryDialog.show();
                if (mRetryDialog.getWindow() != null) {
                    WindowManager.LayoutParams lp = mRetryDialog.getWindow().getAttributes();
                    lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8;
                    lp.gravity = Gravity.CENTER;
                    mRetryDialog.getWindow().setAttributes(lp);
                }
            }
        });
    }

    private void showUploadDialog(File file) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                dismissDialog(mUploadDialog);
                AlertDialog.Builder builder = new AlertDialog.Builder(PrompterActivity.this);
                builder.setTitle("Upload");
                builder.setMessage(file != null ? file.getName() : "");
                builder.setNegativeButton(R.string.btn_cancel, null);
                builder.setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        uploadFile();
                    }
                });

                mUploadDialog = builder.create();
                mUploadDialog.show();
                if (mUploadDialog.getWindow() != null) {
                    WindowManager.LayoutParams lp = mUploadDialog.getWindow().getAttributes();
                    lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8;
                    lp.gravity = Gravity.CENTER;
                    mUploadDialog.getWindow().setAttributes(lp);
                }
            }
        });
    }

    private void nextPage() {
        if (isFollowRunning) {
            ToastUtil.toast(this, "跟读进行中，无法翻页");
            return;
        }
        VNCommon.setPrompterPageDown(null);
    }

    private void prePage() {
        if (isFollowRunning) {
            ToastUtil.toast(this, "跟读进行中，无法翻页");
            return;
        }
        VNCommon.setPrompterPageUp(null);
    }

    private Gson gson = new Gson();
    private VNPrompterListener vnPrompterListener = new VNPrompterListener() {
        @Override
        public void onPageChanged(VNPrompterPage vnPrompterPage) {
            LogUtil.i(" -- " + gson.toJson(vnPrompterPage));
            LogUtil.i(" -- PRE " + vnPrompterPage.getPreText().getContent());
            LogUtil.i(" -- CUR " + vnPrompterPage.getCurText().getContent());
            LogUtil.i(" -- NEXT " + vnPrompterPage.getNextText().getContent());

            int curTextStartIdx = vnPrompterPage.getCurText().getStart();
            int curTextEndIdx = vnPrompterPage.getCurText().getEnd();
            int preTextStartIdx = vnPrompterPage.getPreText().getStart();
            int preTextEndIdx = vnPrompterPage.getPreText().getEnd();
            int nextTextStartIdx = vnPrompterPage.getNextText().getStart();
            int nextTextEndIdx = vnPrompterPage.getNextText().getEnd();

            // 高亮显示当前文本区间以及前后文本
            highlightAllTexts(preTextStartIdx, preTextEndIdx, curTextStartIdx, curTextEndIdx, nextTextStartIdx, nextTextEndIdx);
            String content = loadContentFromFile(mLocalFile);
            if (content != null) {
                curCharStartBound = convertByteIndexToCharIndex(content, curTextStartIdx);
                curCharEndBound = convertByteIndexToCharIndex(content, curTextEndIdx);
                nextCharStartBound = convertByteIndexToCharIndex(content, nextTextStartIdx);
                nextCharEndBound = convertByteIndexToCharIndex(content, nextTextEndIdx);
                lastCurEndForFlip = curCharEndBound;
                autoFlipTriggered = false;
            }
        }

        @Override
        public void onLoadStart() {
            LogUtil.mark();
            showProgressDialog("Loading...");
        }

        @Override
        public void onLoadEnd() {
            LogUtil.mark();
            dismissProgressDialog();
        }
    };

    private AiwaysGestureManager.AiwaysGestureListener aiwaysGestureListener = new AiwaysGestureManager.AiwaysGestureListener() {
        @Override
        public boolean onSingleTapUp(MotionEvent motionEvent) {
            return false;
        }

        @Override
        public boolean onDoubleTap(MotionEvent motionEvent) {
            return false;
        }

        @Override
        public void onLongPress(MotionEvent e) {
        }

        @Override
        public boolean onDown(MotionEvent e) {
            return false;
        }

        @Override
        public boolean onUp(MotionEvent motionEvent) {
            return false;
        }

        @Override
        public boolean onScale(ScaleGestureDetector detector) {
            return false;
        }

        @Override
        public boolean onScaleBegin(ScaleGestureDetector detector) {
            return false;
        }

        @Override
        public void onScaleEnd(ScaleGestureDetector detector) {

        }

        @Override
        public boolean singleFingeronSlipProcess(MotionEvent e1, MotionEvent e2, float dx, float dy) {
            return false;
        }

        @Override
        public boolean singleFingerSlipAction(AiwaysGestureManager.GestureEvent gestureEvent, MotionEvent startEvent, MotionEvent endEvent, float velocity) {
            switch (gestureEvent) {
                case SINGLE_GINGER_LEFT_SLIP:
                    break;
                case SINGLE_GINGER_RIGHT_SLIP:
                    break;
                case SINGLE_GINGER_UP_SLIP:
                    nextPage();
                    break;
                case SINGLE_GINGER_DOWN_SLIP:
                    prePage();
                    break;
                default:
            }
            return false;
        }

        @Override
        public boolean mutiFingerSlipProcess(AiwaysGestureManager.GestureEvent gestureEvent, float startX, float startY, float endX, float endY, float moveX, float moveY) {
            return false;
        }

        @Override
        public boolean mutiFingerSlipAction(AiwaysGestureManager.GestureEvent gestureEvent, float startX, float startY, float endX, float endY, float velocityX, float velocityY) {
            return false;
        }
    };

    private static final String MMKV_KEY_PROMPTER_CONFIG = "prompterConfig";
    private PrompterConfig prompterConfig;

    private void loadPrompterConfig() {
        PrompterConfig config = (PrompterConfig) MmkvUtil.getInstance().decodeParcelable(MMKV_KEY_PROMPTER_CONFIG, PrompterConfig.class);
        if (null == config) {
            prompterConfig = new PrompterConfig();
            prompterConfig.setCustomFontSize(false);
            prompterConfig.setFontSize(24);
            prompterConfig.setShowContext(true);
            prompterConfig.setConvertLineBreaks(true); // 默认转换换行符，保持向后兼容
        } else {
            prompterConfig = config;
        }
    }

    private void savePrompterConfig() {
        MmkvUtil.getInstance().encodeParcelable(MMKV_KEY_PROMPTER_CONFIG, prompterConfig);
    }

    private AlertDialog.Builder configDialogBuilder;
    private Dialog configDialog;

    private void showConfigDialog() {
        LayoutInflater inflater = LayoutInflater.from(this);
        View dialogView = inflater.inflate(R.layout.dialog_prompter_config, null);

        SwitchCompat showContextSwitch = dialogView.findViewById(R.id.switch_show_context);
        showContextSwitch.setChecked(prompterConfig.isShowContext());

        SwitchCompat convertLineBreaksSwitch = dialogView.findViewById(R.id.switch_convert_line_breaks);
        convertLineBreaksSwitch.setChecked(prompterConfig.isConvertLineBreaks());

        ImageView fontSizeIncrease = dialogView.findViewById(R.id.iv_font_size_increase);
        ImageView fontSizeDecrease = dialogView.findViewById(R.id.iv_font_size_decrease);
        TextView fontSizeTv = dialogView.findViewById(R.id.tv_font_size);
        fontSizeTv.setText(String.valueOf(prompterConfig.getFontSize()));

        Button closeBtn = dialogView.findViewById(R.id.btn_close);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissConfigDialog();
                finish();
            }
        });

        showContextSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                prompterConfig.setShowContext(isChecked);
                savePrompterConfig();
            }
        });

        convertLineBreaksSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                prompterConfig.setConvertLineBreaks(isChecked);
                savePrompterConfig();
            }
        });

        fontSizeIncrease.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prompterConfig.setFontSize(prompterConfig.getFontSize() + 1);
                savePrompterConfig();
                fontSizeTv.setText(String.valueOf(prompterConfig.getFontSize()));
            }
        });

        fontSizeDecrease.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prompterConfig.setFontSize(prompterConfig.getFontSize() - 1);
                savePrompterConfig();
                fontSizeTv.setText(String.valueOf(prompterConfig.getFontSize()));
            }
        });

        configDialogBuilder = new AlertDialog.Builder(this);
        configDialogBuilder.setView(dialogView);
        configDialog = configDialogBuilder.create();
        configDialog.show();

        Window window = configDialog.getWindow();
        if (null != window) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 10;
            lp.gravity = Gravity.BOTTOM;
            window.setAttributes(lp);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(0.3f);
        }
    }

    private void dismissConfigDialog() {
        if (null != configDialog) {
            configDialog.dismiss();
        }
    }

    /**
     * 高亮显示所有文本区间（前文、当前文本、后文）
     *
     * @param preStartByteIndex  前文字节起始位置
     * @param preEndByteIndex    前文字节结束位置
     * @param curStartByteIndex  当前文本字节起始位置
     * @param curEndByteIndex    当前文本字节结束位置
     * @param nextStartByteIndex 后文字节起始位置
     * @param nextEndByteIndex   后文字节结束位置
     */
    private void highlightAllTexts(int preStartByteIndex, int preEndByteIndex,
                                   int curStartByteIndex, int curEndByteIndex,
                                   int nextStartByteIndex, int nextEndByteIndex) {
        if (mLocalFile == null || !mLocalFile.exists()) {
            return;
        }

        try {
            // 读取文件内容
            String content = loadContentFromFile(mLocalFile);
            if (content == null || content.isEmpty()) {
                return;
            }

            byte[] contentBytes = content.getBytes("UTF-8");
            SpannableString spannableString = new SpannableString(content);

            // 定义颜色
            int currentHighlightColor = ContextCompat.getColor(this, R.color.bg_main_gradient_start); // 当前文本高亮色
            int contextHighlightColor = ContextCompat.getColor(this, R.color.bg_main_gradient_end); // 前后文本高亮色（更浅）

            // 高亮前文
            if (preStartByteIndex >= 0 && preEndByteIndex > preStartByteIndex && preEndByteIndex <= contentBytes.length) {
                int preCharStart = convertByteIndexToCharIndex(content, preStartByteIndex);
                int preCharEnd = convertByteIndexToCharIndex(content, preEndByteIndex);
                if (preCharStart >= 0 && preCharEnd <= content.length() && preCharStart < preCharEnd) {
                    BackgroundColorSpan preSpan = new BackgroundColorSpan(contextHighlightColor);
                    spannableString.setSpan(preSpan, preCharStart, preCharEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    LogUtil.i("Highlighted preText from char " + preCharStart + " to " + preCharEnd);
                }
            }

            // 高亮当前文本
            if (curStartByteIndex >= 0 && curEndByteIndex > curStartByteIndex && curEndByteIndex <= contentBytes.length) {
                int curCharStart = convertByteIndexToCharIndex(content, curStartByteIndex);
                int curCharEnd = convertByteIndexToCharIndex(content, curEndByteIndex);
                if (curCharStart >= 0 && curCharEnd <= content.length() && curCharStart < curCharEnd) {
                    BackgroundColorSpan curSpan = new BackgroundColorSpan(currentHighlightColor);
                    spannableString.setSpan(curSpan, curCharStart, curCharEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    LogUtil.i("Highlighted curText from char " + curCharStart + " to " + curCharEnd);
                }
            }

            // 高亮后文
            if (nextStartByteIndex >= 0 && nextEndByteIndex > nextStartByteIndex && nextEndByteIndex <= contentBytes.length) {
                int nextCharStart = convertByteIndexToCharIndex(content, nextStartByteIndex);
                int nextCharEnd = convertByteIndexToCharIndex(content, nextEndByteIndex);
                if (nextCharStart >= 0 && nextCharEnd <= content.length() && nextCharStart < nextCharEnd) {
                    BackgroundColorSpan nextSpan = new BackgroundColorSpan(contextHighlightColor);
                    spannableString.setSpan(nextSpan, nextCharStart, nextCharEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    LogUtil.i("Highlighted nextText from char " + nextCharStart + " to " + nextCharEnd);
                }
            }

            // 设置到TextView
            mContentTv.setText(spannableString);

            // 滚动到当前文本位置
            if (curStartByteIndex >= 0 && curEndByteIndex > curStartByteIndex && curEndByteIndex <= contentBytes.length) {
                int curCharStart = convertByteIndexToCharIndex(content, curStartByteIndex);
                if (curCharStart >= 0 && curCharStart < content.length()) {
                    scrollToCharPosition(curCharStart);
                }
            }

        } catch (Exception e) {
            LogUtil.i("Error highlighting all texts: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 将字节索引转换为字符索引
     *
     * @param content   文本内容
     * @param byteIndex 字节索引
     * @return 字符索引
     */
    private int convertByteIndexToCharIndex(String content, int byteIndex) {
        try {
            byte[] contentBytes = content.getBytes("UTF-8");

            if (byteIndex <= 0) {
                return 0;
            }

            if (byteIndex >= contentBytes.length) {
                return content.length();
            }

            // 逐字符检查，找到对应的字符位置
            int currentByteIndex = 0;
            for (int charIndex = 0; charIndex < content.length(); charIndex++) {
                String currentChar = content.substring(charIndex, charIndex + 1);
                byte[] charBytes = currentChar.getBytes("UTF-8");

                if (currentByteIndex + charBytes.length > byteIndex) {
                    return charIndex;
                }

                currentByteIndex += charBytes.length;

                if (currentByteIndex == byteIndex) {
                    return charIndex + 1;
                }
            }

            return content.length();
        } catch (Exception e) {
            LogUtil.i("Error converting byte index to char index: " + e.getMessage());
            return 0;
        }
    }

    /**
     * 滚动到指定字符位置，使其显示在控件中间
     *
     * @param charPosition 字符位置
     */
    private void scrollToCharPosition(int charPosition) {
        if (mContentTv == null || mContentTv.getLayout() == null) {
            LogUtil.i("TextView or Layout is null, cannot scroll");
            return;
        }

        try {
            Layout layout = mContentTv.getLayout();

            // 获取字符位置对应的行号
            int line = layout.getLineForOffset(charPosition);

            // 获取该行的顶部位置
            int lineTop = layout.getLineTop(line);

            // 计算TextView的高度
            int textViewHeight = mContentTv.getHeight();

            // 计算滚动位置，使目标行显示在控件中间
            int scrollY = lineTop - (textViewHeight / 2);

            // 确保滚动位置不超出边界
            int maxScrollY = Math.max(0, mContentTv.getLayout().getHeight() - textViewHeight);
            scrollY = Math.max(0, Math.min(scrollY, maxScrollY));

            LogUtil.i("Scrolling to char position " + charPosition + ", line " + line + ", scrollY " + scrollY);

            // 使用平滑滚动
            smoothScrollTo(scrollY);

        } catch (Exception e) {
            LogUtil.i("Error scrolling to char position: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 平滑滚动到指定Y位置
     *
     * @param targetY 目标Y位置
     */
    private void smoothScrollTo(int targetY) {
        if (mContentTv == null) {
            return;
        }

        int startY = mContentTv.getScrollY();

        ValueAnimator animator = ValueAnimator.ofInt(startY, targetY);
        animator.setDuration(500); // 500毫秒动画时长
        animator.setInterpolator(new DecelerateInterpolator());

        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                int animatedValue = (int) animation.getAnimatedValue();
                mContentTv.scrollTo(0, animatedValue);
            }
        });

        animator.start();
        LogUtil.i("Started smooth scroll from " + startY + " to " + targetY);
    }

    private void initKeepAliveTimer() {
        mKeepAliveHandler = new Handler();
        mKeepAliveRunnable = new Runnable() {
            @Override
            public void run() {
                DeviceManager.getInstance().requestSendKeepAlive();
                if (mKeepAliveHandler != null) {
                    mKeepAliveHandler.postDelayed(this, KEEP_ALIVE_INTERVAL_MS);
                }
            }
        };
    }

    private void startKeepAliveTimer() {
        if (mKeepAliveHandler != null && mKeepAliveRunnable != null) {
            mKeepAliveHandler.removeCallbacks(mKeepAliveRunnable);
            DeviceManager.getInstance().requestSendKeepAlive();
            mKeepAliveHandler.postDelayed(mKeepAliveRunnable, KEEP_ALIVE_INTERVAL_MS);
            LogUtil.i("PrompterActivity keep-alive timer started");
        }
    }

    private void stopKeepAliveTimer() {
        if (mKeepAliveHandler != null && mKeepAliveRunnable != null) {
            mKeepAliveHandler.removeCallbacks(mKeepAliveRunnable);
            LogUtil.i("PrompterActivity keep-alive timer stopped");
        }
    }

    // 跟读模式相关
    private FollowAligner followAligner;
    private boolean followModeEnabled = true;
    private UnderlineSpan lastFollowSpan;
    private BackgroundColorSpan lastFollowBgSpan;
    private int lastFollowStart = -1;
    private int lastFollowEnd = -1;
    private long lastFollowUiTs = 0L;
    private int curCharStartBound = 0;
    private int curCharEndBound = 0;
    private int nextCharStartBound = 0;
    private int nextCharEndBound = 0;
    private int lastCurEndForFlip = -1;
    private boolean autoFlipTriggered = false;
    private int tailTriggerChars = 8;
    private boolean autoFlipEnabled = true;
    private boolean crossNextStartEnabled = true;

    // 简化的跟读对齐器（窗口化近似匹配）
    private static class FollowAligner {
        private final String originalText;
        private final String normalizedText;
        private int docPtr = 0;

        private final int backWindow = 100;
        private final int fwdWindow = 260;
        private final int maxJumpChars = 60;
        private final double midThreshold = 0.82;
        private final double finalThreshold = 0.90;
        private final int tailPad = 2;
        private int stableCount = 0;
        private final int needStable = 2;

        FollowAligner(String text) {
            this.originalText = text;
            this.normalizedText = normalize(text);
        }

        // 将跟读指针移动到指定字符位置（用于“开始跟读”时对齐到当前可见行）
        void seekToChar(int pos) {
            if (pos < 0) pos = 0;
            if (pos > originalText.length()) pos = originalText.length();
            this.docPtr = pos;
            // 重置稳定计数，避免旧片段稳定导致不前进
            stableCount = 0;
        }

        FollowResult update(String segment, boolean isFinal) {
            String segNorm = normalize(segment);
            if (segNorm.isEmpty()) return null;

            int len = segNorm.length();
            if (len <= 2) return null;
            int focusLen = len;
            if (len >= 10) {
                focusLen = Math.min(12, len);
            }
            String segFocus = (focusLen == len) ? segNorm : segNorm.substring(len - focusLen);
            LogUtil.i("FA.update len=" + len + " focusLen=" + segFocus.length() + " isFinal=" + isFinal);

            int nLen = normalizedText.length();
            int bw = (len < 6 ? Math.min(backWindow, 60) : backWindow);
            int fw = (len < 6 ? Math.min(fwdWindow, 160) : fwdWindow);
            int start = Math.max(0, docPtr - bw);
            int end = Math.min(nLen, docPtr + fw);
            String window = normalizedText.substring(start, end);
            LogUtil.i("FA.window docPtr=" + docPtr + " bw=" + bw + " fw=" + fw + " start=" + start + " end=" + end);

            int idxInWindow = window.indexOf(segFocus);
            int bestPos;
            double score;

            if (idxInWindow >= 0) {
                bestPos = start + idxInWindow;
                score = 1.0;
            } else {
                Match m = fuzzyBest(window, segFocus);
                bestPos = (m.pos >= 0) ? (start + m.pos) : -1;
                score = m.score;
            }
            LogUtil.i("FA.match pos=" + bestPos + " score=" + score);

            if (bestPos < 0) {
                stableCount = 0;
                LogUtil.i("FA.nomatch docPtr=" + docPtr);
                return null;
            }

            int charStart = bestPos;
            int charEnd = Math.min(bestPos + segFocus.length(), nLen);
            double midT = (len < 6 ? Math.max(0.88, midThreshold) : (len >= 10 ? 0.55 : midThreshold));
            double finalT = (len < 6 ? Math.max(0.93, finalThreshold) : (len >= 10 ? 0.55 : finalThreshold));
            int maxJump = maxJumpChars;
            int tail = tailPad;
            int needStb = (len < 6 ? 2 : needStable);
            LogUtil.i("FA.threshold mid=" + midT + " final=" + finalT + " needStb=" + needStb + " charStart=" + charStart + " charEnd=" + charEnd);

            if (!isFinal) {
                if (score < midT) {
                    stableCount = 0;
                    LogUtil.i("FA.reject nonfinal score=" + score);
                    return null;
                }
                if (score >= midT) {
                    stableCount++;
                    LogUtil.i("FA.stableCount=" + stableCount);
                    if (stableCount >= needStb) {
                        int target = Math.max(docPtr, charEnd - tail);
                        int oldPtr = docPtr;
                        docPtr = Math.min(target, docPtr + maxJump);
                        stableCount = 0;
                        LogUtil.i("FA.advance nonfinal from=" + oldPtr + " to=" + docPtr + " target=" + target);
                    }
                }
            } else {
                if (score < finalT) {
                    stableCount = 0;
                    LogUtil.i("FA.reject final score=" + score);
                    return null;
                }
                int oldPtr = docPtr;
                docPtr = charEnd;
                stableCount = 0;
                LogUtil.i("FA.advance final from=" + oldPtr + " to=" + docPtr);
            }

            LogUtil.i("FA.return start=" + charStart + " end=" + charEnd + " score=" + score);
            return new FollowResult(charStart, charEnd, score);
        }

        private static String normalize(String s) {
            // 保留长度一致的规范化：ASCII 字母小写、去除控制字符
            StringBuilder sb = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c >= 'A' && c <= 'Z') {
                    sb.append((char) (c + 32));
                } else if (c == '\r') {
                    // 跳过\r，保持与读取逻辑一致
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private static class Match {
            int pos;
            double score;

            Match(int p, double s) {
                pos = p;
                score = s;
            }
        }

        private static Match fuzzyBest(String hay, String needle) {
            int hLen = hay.length();
            int nLen = needle.length();
            int bestPos = -1;
            double bestScore = 0.0;
            if (nLen == 0) return new Match(-1, 0.0);
            for (int i = 0; i + nLen <= hLen; i++) {
                int match = 0;
                for (int j = 0; j < nLen; j++) {
                    char hc = hay.charAt(i + j);
                    char nc = needle.charAt(j);
                    if (hc == nc) {
                        match++;
                    } else if (isWeakDiff(hc, nc)) {
                        match += 0.5; // 弱差异给半分
                    }
                }
                double score = match / (double) nLen;
                if (score > bestScore) {
                    bestScore = score;
                    bestPos = i;
                }
            }
            return new Match(bestPos, bestScore);
        }

        private static boolean isWeakDiff(char a, char b) {
            // 标点/空白弱差异
            if (Character.isWhitespace(a) && Character.isWhitespace(b)) return true;
            String punct = ",.;:!?，。！？；：、";
            return punct.indexOf(a) >= 0 && punct.indexOf(b) >= 0;
        }

        static class FollowResult {
            final int charStart;
            final int charEnd;
            final double score;

            FollowResult(int s, int e, double sc) {
                charStart = s;
                charEnd = e;
                score = sc;
            }
        }
    }

    // 叠加跟读样式并滚动到位置
    private void applyFollowHighlight(final int startCharIndex, final int endCharIndex) {
        runOnUiThread(() -> {
            CharSequence cs = mContentTv.getText();
            Spannable spannable;
            if (cs instanceof Spannable) {
                spannable = (Spannable) cs;
            } else {
                spannable = new SpannableString(cs);
                mContentTv.setText(spannable);
            }

            if (lastFollowSpan != null) {
                spannable.removeSpan(lastFollowSpan);
            }
            if (lastFollowBgSpan != null) {
                spannable.removeSpan(lastFollowBgSpan);
            }
            int s = startCharIndex;
            int e = endCharIndex;
            if (s < 0) s = 0;
            if (e > cs.length()) e = cs.length();
            if (s >= e) return;

            UnderlineSpan span = new UnderlineSpan();
            int highlightColor = ContextCompat.getColor(this, R.color.bg_main_gradient_start);
            BackgroundColorSpan bgSpan = new BackgroundColorSpan(highlightColor);
            spannable.setSpan(span, s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            spannable.setSpan(bgSpan, s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            lastFollowSpan = span;
            lastFollowBgSpan = bgSpan;
            lastFollowStart = s;
            lastFollowEnd = e;
            // 强制刷新 TextView，确保样式变更立即可见
            mContentTv.setText(spannable);
            scrollToCharPosition(s);
        });
    }

    // STT 跟读入口（由外部服务调用）
    public void onSttSegment(String text, boolean isFinal) {
        LogUtil.i((isFinal ? "1" : "0") + " -> " + text);
        if (!followModeEnabled || text == null || text.isEmpty()) {
            return;
        }
        if (followAligner == null) {
            String content = loadContentFromFile(mLocalFile);
            if (content == null) return;
            followAligner = new FollowAligner(content);
        }
        FollowAligner.FollowResult res = followAligner.update(text, isFinal);
        if (res == null) {
            LogUtil.i("FollowUI.res=null");
        }
        if (res != null && res.charStart >= 0 && res.charEnd > res.charStart) {
            // 对非最终结果进行抖动抑制：节流 + 单调前进 + 置信度门槛
            if (!isFinal) {
                long now = System.currentTimeMillis();
                // 节流：至少间隔120ms再更新一次UI
                if (now - lastFollowUiTs < 120) {
                    LogUtil.i("FollowUI.drop throttle dt=" + (now - lastFollowUiTs));
                    return;
                }
                // 单调前进：避免回跳到之前位置（允许少量回退5字符）
                if (lastFollowStart >= 0 && res.charStart < (lastFollowStart - 5)) {
                    LogUtil.i("FollowUI.drop monotonic lastStart=" + lastFollowStart + " newStart=" + res.charStart);
                    return;
                }
                int segLen = res.charEnd - res.charStart;
                double minScore = (segLen < 6 ? 0.88 : (segLen >= 10 ? 0.55 : 0.80));
                if (res.score < minScore) {
                    LogUtil.i("FollowUI.drop minScore score=" + res.score + " min=" + minScore + " len=" + segLen);
                    return;
                }
                if (segLen < 6 && lastFollowStart >= 0 && (res.charStart - lastFollowStart) > 120) {
                    LogUtil.i("FollowUI.drop shortDistance delta=" + (res.charStart - lastFollowStart));
                    return;
                }
            }
            LogUtil.i("FollowUI.apply isFinal=" + isFinal + " start=" + res.charStart + " end=" + res.charEnd + " score=" + res.score);
            applyFollowHighlight(res.charStart, res.charEnd);
            lastFollowUiTs = System.currentTimeMillis();

            if (autoFlipEnabled) {
                int tail = Math.max(1, tailTriggerChars);
                boolean nearEnd = (curCharEndBound > 0) && (res.charEnd >= Math.max(0, curCharEndBound - tail));
                boolean intoNext = crossNextStartEnabled && (nextCharStartBound > 0) && (res.charStart >= nextCharStartBound || res.charEnd >= nextCharStartBound);
                if (!autoFlipTriggered && (nearEnd || intoNext)) {
                    autoFlipTriggered = true;
                    VNCommon.setPrompterPageDown(null);
                }
            }
        }
    }

    private WorkerCallback workerCallback = new WorkerCallback() {
        @Override
        public void onWorkerInitComplete(String funcType, String engineType, String audioSource) {

        }

        @Override
        public void onWorkerStarting() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    updateFollowBtn();
                }
            });
        }

        @Override
        public void onWorkerStart() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    updateFollowBtn();
                }
            });
        }

        @Override
        public void onWorkerStopping() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    updateFollowBtn();
                }
            });
        }

        @Override
        public void onWorkerStop() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    updateFollowBtn();
                }
            });
        }

        @Override
        public void onWorkerErr(int code, String msg, String cause) {
            // 认证失败等错误提示复用 HomeActivity 风格
            ToastUtil.toast(PrompterActivity.this, msg);
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    updateFollowBtn();
                }
            });
        }

        @Override
        public void onEngineStart() {

        }

        @Override
        public void onEngineStop() {

        }

        @Override
        public void onEngineErr(int code, String msg, String cause) {
            ToastUtil.toast(PrompterActivity.this, msg);
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    updateFollowBtn();
                }
            });
        }

        @Override
        public void onEngineTick(long time) {

        }

        @Override
        public void onRecorderStart(String audioFilePath, String audioFileName) {

        }

        @Override
        public void onRecorderStop() {

        }

        @Override
        public void onRecorderErr(int code, String msg, String cause) {
            ToastUtil.toast(PrompterActivity.this, msg);
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    updateFollowBtn();
                }
            });
        }

        @Override
        public void onSttMessage(int type, String transcribeStr, String translateStr, boolean isEnd) {
            LogUtil.i("SttMsg type=" + type + " len=" + (transcribeStr == null ? 0 : transcribeStr.length()) + " isEnd=" + isEnd);
            onSttSegment(transcribeStr, isEnd);
        }

        @Override
        public void onSysMessage(int level, String msg) {

        }

        @Override
        public void onHintMessage(String transcribeHintStr, String translateHintStr) {

        }

        @Override
        public void onAudioTrackStateChanged(boolean silence) {

        }
    };
}
