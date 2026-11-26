package com.jueyuantech.glasses.scene.prompter;

import android.app.Activity;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.ServiceConnection;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.bean.PrompterConfig;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.RemoteViewCoordinator;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNUtils;
import com.jueyuantech.venussdk.bean.VNFile;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public class PrompterProActivity extends AppCompatActivity implements View.OnClickListener {

    private static final int REQ_IMPORT = 1;
    private static final int REQ_EDIT = 2;
    private static final String PROMPTER_DIR_NAME = "VenusPrompter";
    private static final String VN_DIR = "/jyt_d/apps/prompter";
    private static final String EXTRA_FILE_PATH = "extra_file_path";
    private static final String MMKV_KEY_PROMPTER_CONFIG = "prompterConfig";

    private ImageView mBackIv;
    private ImageView mSettingsIv;
    private Button mNewBtn;
    private Button mImportBtn;
    private RecyclerView mDocsRv;
    private TextView mDocsEmptyTv;

    private final Handler mUiHandler = new Handler();
    private File mPrompterDir;
    private final List<DocItem> mDocs = new ArrayList<>();
    private DocsAdapter mDocsAdapter;
    private PrompterProService mService;
    private boolean mServiceBound;
    private String mRunningDocPath;
    private final AtomicInteger mRefreshSeq = new AtomicInteger(0);
    private final Object mDocsLock = new Object();
    private Map<VNFileKey, DocItem> mDocMap = new HashMap<>();

    private final PrompterProService.RunningDocListener mRunningDocListener = new PrompterProService.RunningDocListener() {
        @Override
        public void onRunningDocChanged(String filePath) {
            mRunningDocPath = filePath;
            mDocsAdapter.notifyDataSetChanged();
        }
    };

    private final ServiceConnection mServiceConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            PrompterProService.LocalBinder binder = (PrompterProService.LocalBinder) service;
            mService = binder.getService();
            mServiceBound = true;
            mRunningDocPath = mService.getRunningDocPath();
            mService.addRunningDocListener(mRunningDocListener);
            mDocsAdapter.notifyDataSetChanged();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mServiceBound = false;
            if (mService != null) {
                mService.removeRunningDocListener(mRunningDocListener);
            }
            mService = null;
            mRunningDocPath = null;
            mDocsAdapter.notifyDataSetChanged();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_prompter_pro);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mPrompterDir = getExternalFilesDir(PROMPTER_DIR_NAME);
        if (mPrompterDir != null && !mPrompterDir.exists()) {
            mPrompterDir.mkdirs();
        }

        mBackIv = findViewById(R.id.iv_back);
        mSettingsIv = findViewById(R.id.iv_settings);
        mBackIv.setOnClickListener(this);
        mSettingsIv.setOnClickListener(this);

        mNewBtn = findViewById(R.id.btn_home_new);
        mImportBtn = findViewById(R.id.btn_home_import);
        mNewBtn.setOnClickListener(this);
        mImportBtn.setOnClickListener(this);

        mDocsRv = findViewById(R.id.rv_docs);
        mDocsEmptyTv = findViewById(R.id.tv_docs_empty);
        mDocsAdapter = new DocsAdapter();
        mDocsRv.setLayoutManager(new LinearLayoutManager(this));
        mDocsRv.setAdapter(mDocsAdapter);

        refreshDocs();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDocs();
    }

    @Override
    protected void onStart() {
        super.onStart();
        bindService(new Intent(this, PrompterProService.class), mServiceConn, BIND_AUTO_CREATE);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (mServiceBound) {
            if (mService != null) {
                mService.removeRunningDocListener(mRunningDocListener);
            }
            unbindService(mServiceConn);
            mServiceBound = false;
        }
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.iv_back) {
            exitToRemoteHome();
            return;
        }
        if (id == R.id.iv_settings) {
            startActivity(new Intent(this, PrompterProSettingsActivity.class));
            return;
        }
        if (id == R.id.btn_home_new) {
            Intent i = new Intent(this, PrompterProEditActivity.class);
            startActivityForResult(i, REQ_EDIT);
            return;
        }
        if (id == R.id.btn_home_import) {
            chooseFile();
            return;
        }
    }

    /**先把眼镜端远程 view 切回 HOME（同时触发 PrompterProService 本地清理）*/
    private void exitToRemoteHome() {
        RemoteViewCoordinator.stopActiveViewAndGoHome(
                this,
                this::finish,
                (code, msg) -> runOnUiThread(() -> {
                    UserPromptHelper.showSetViewFailure(getApplicationContext(),
                            "prompter.list.setViewHome", code, msg);
                    finish();
                })
        );
    }

    @Override
    public void onBackPressed() {
        exitToRemoteHome();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMPORT) {
            if (resultCode != Activity.RESULT_OK) return;
            if (data == null) return;
            Uri uri = data.getData();
            if (uri == null) return;

            long size = getFileSize(uri);
            if (size > PrompterProUtils.getImportFileSizeLimitBytes()) {
                ToastUtil.toast(this,
                        getString(R.string.prompter_file_size_oom, PrompterProUtils.getImportFileSizeLimitKb()));
                return;
            }

            ToastUtil.toast(this, getString(R.string.prompter_file_loading));
            mUiHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    File file = saveFileWithConfig(uri);
                    if (file == null) {
                        ToastUtil.toast(PrompterProActivity.this, getString(R.string.prompter_file_load_err_1));
                        return;
                    }
                    refreshDocs();
                    refreshRemoteFileListIfNeeded();
                    openPreview(file);
                }
            }, 300);
            return;
        }

        if (requestCode == REQ_EDIT) {
            if (resultCode != Activity.RESULT_OK) return;
            if (data == null) return;
            String path = data.getStringExtra(EXTRA_FILE_PATH);
            if (TextUtils.isEmpty(path)) return;
            File file = new File(path);
            refreshDocs();
            refreshRemoteFileListIfNeeded();
            openPreview(file);
        }
    }

    private void refreshRemoteFileListIfNeeded() {
        if (mServiceBound && mService != null) {
            mService.refreshFileListMenuIfRemotePrompterActive();
            return;
        }
        Intent intent = new Intent(this, PrompterProService.class);
        intent.setAction(PrompterProService.ACTION_REFRESH_FILE_LIST_IF_ACTIVE);
        startService(intent);
    }

    private void refreshDocs() {
        int seq = mRefreshSeq.incrementAndGet();

        Map<VNFileKey, DocItem> localMap = new HashMap<>();
        if (mPrompterDir != null && mPrompterDir.exists()) {
            File[] files = mPrompterDir.listFiles();
            if (files != null) {
                Arrays.sort(files, new Comparator<File>() {
                    @Override
                    public int compare(File o1, File o2) {
                        return Long.compare(o2.lastModified(), o1.lastModified());
                    }
                });
                for (File f : files) {
                    if (f == null || !f.isFile()) continue;
                    VNFile localVnFile = buildLocalVnFile(f);
                    VNFileKey key = VNFileKey.from(localVnFile, f.getName());
                    DocItem item = localMap.get(key);
                    if (item == null) {
                        item = DocItem.fromLocalFile(f);
                        localMap.put(key, item);
                    } else {
                        item.applyLocalFile(f);
                    }
                }
            }
        }

        synchronized (mDocsLock) {
            mDocMap = localMap;
        }
        applyDocMapToList(localMap);
        fetchRemoteDocs(seq);
    }

    private void fetchRemoteDocs(int seq) {
        VNCommonCallBack<List<VNFile>> cb = new VNCommonCallBack<List<VNFile>>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(List<VNFile> list) {
                if (seq != mRefreshSeq.get()) return;
                if (list == null) list = Collections.emptyList();

                Map<VNFileKey, DocItem> snapshot;
                synchronized (mDocsLock) {
                    for (VNFile remote : list) {
                        if (remote == null) continue;
                        Integer type = remote.getType();
                        if (type != null && type != 1) continue;
                        VNFileKey key = VNFileKey.from(remote, remote.getName());
                        DocItem item = mDocMap.get(key);
                        if (item == null) {
                            item = DocItem.fromRemoteFile(remote);
                            mDocMap.put(key, item);
                        } else {
                            item.applyRemoteFile(remote);
                        }
                    }
                    snapshot = new HashMap<>(mDocMap);
                }

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (seq != mRefreshSeq.get()) return;
                        applyDocMapToList(snapshot);
                    }
                });
            }

            @Override
            public void onError(int code, String msg) {
                if (seq != mRefreshSeq.get()) return;
                LogUtil.i("getFileList onError code=" + code + " msg=" + msg);
            }
        };

        DeviceManager.getInstance().requestFileList(VN_DIR, cb);
    }

    private VNFile buildLocalVnFile(File file) {
        if (file == null) return null;
        try {
            return VNUtils.initVNFile(file, VN_DIR);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void applyDocMapToList(Map<VNFileKey, DocItem> map) {
        List<DocItem> list = new ArrayList<>(map.values());
        Collections.sort(list, new Comparator<DocItem>() {
            @Override
            public int compare(DocItem o1, DocItem o2) {
                boolean l1 = o1 != null && o1.localFile != null;
                boolean l2 = o2 != null && o2.localFile != null;
                if (l1 && l2) {
                    return Long.compare(o2.localLastModified, o1.localLastModified);
                }
                if (l1) return -1;
                if (l2) return 1;
                String n1 = o1 != null ? o1.name : "";
                String n2 = o2 != null ? o2.name : "";
                return n1.compareToIgnoreCase(n2);
            }
        });
        if (!PrompterProUtils.shouldShowRemoteOnlyFiles()) {
            List<DocItem> filtered = new ArrayList<>();
            for (DocItem item : list) {
                if (item != null && item.localFile != null) {
                    filtered.add(item);
                }
            }
            list = filtered;
        }

        mDocs.clear();
        mDocs.addAll(list);
        mDocsAdapter.notifyDataSetChanged();
        boolean empty = mDocs.isEmpty();
        mDocsEmptyTv.setVisibility(empty ? View.VISIBLE : View.GONE);
        mDocsRv.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    private void openPreview(File file) {
        if (file == null || !file.exists()) {
            ToastUtil.toast(this, getString(R.string.prompter_file_load_err_2));
            return;
        }
        Intent i = PrompterProPreviewActivity.newIntent(this, file.getAbsolutePath());
        startActivity(i);
    }

    private void openLive(File file) {
        if (file == null || !file.exists()) {
            ToastUtil.toast(this, getString(R.string.prompter_file_load_err_2));
            return;
        }
        Intent i = new Intent(this, PrompterProLiveActivity.class);
        i.putExtra(EXTRA_FILE_PATH, file.getAbsolutePath());
        startActivity(i);
    }

    private void chooseFile() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("text/plain");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(intent, getString(R.string.prompter_choose_file_title)), REQ_IMPORT);
    }

    private long getFileSize(Uri uri) {
        long fileSize = 0L;
        if ("content".equals(uri.getScheme())) {
            Cursor cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null) {
                try {
                    if (cursor.moveToFirst()) {
                        int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                        if (sizeIndex != -1) {
                            fileSize = cursor.getLong(sizeIndex);
                        }
                    }
                } finally {
                    cursor.close();
                }
            }
        }
        if (fileSize <= 0) {
            try {
                File f = new File(uri.getPath());
                if (f.exists()) fileSize = f.length();
            } catch (Throwable ignored) {
            }
        }
        return fileSize;
    }

    private String getFileNameFromUri(Uri uri) {
        String fileName = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int displayNameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (displayNameIndex != -1) {
                        fileName = cursor.getString(displayNameIndex);
                    }
                }
            }
        }
        if (fileName == null) {
            fileName = uri.getLastPathSegment();
        }
        return fileName;
    }

    private File saveFileWithConfig(Uri uri) {
        PrompterConfig config = (PrompterConfig) MmkvUtil.getInstance().decodeParcelable(MMKV_KEY_PROMPTER_CONFIG, PrompterConfig.class);
        boolean convertLineBreaks = config == null || config.isConvertLineBreaks();
        return saveFileFromUri(uri, convertLineBreaks);
    }

    private File saveFileFromUri(Uri uri, boolean normalizeLineBreaks) {
        if (mPrompterDir == null) return null;
        String fileName = getFileNameFromUri(uri);
        if (TextUtils.isEmpty(fileName)) {
            fileName = PrompterProUtils.generateDefaultFileName();
        }
        File file = PrompterProUtils.resolveNameConflict(new File(mPrompterDir, fileName));

        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            byte[] rawBytes = PrompterProUtils.readAllBytes(is);
            String text = PrompterProUtils.decodeTextBytes(rawBytes);
            if (text == null) return null;
            if (normalizeLineBreaks) {
                text = PrompterProUtils.normalizeLineBreaks(text);
            }
            if (!PrompterProUtils.writeUtf8Text(file, text)) return null;
            return file;
        } catch (IOException ignored) {
            return null;
        }
    }

    private void showDeleteDialog(DocItem item) {
        if (item == null) return;
        File file = item.localFile;
        String fileName = !TextUtils.isEmpty(item.name)
                ? item.name
                : (file != null ? file.getName() : "");
        boolean hasLocal = file != null;
        boolean hasRemote = item.remoteFile != null;
        if (!hasLocal && !hasRemote) return;

        String message;
        if (hasLocal && hasRemote) {
            message = getString(R.string.prompter_delete_doc_and_remote_message, fileName);
        } else if (hasRemote) {
            message = getString(R.string.prompter_delete_remote_doc_message, fileName);
        } else {
            message = getString(R.string.prompter_delete_doc_message, fileName);
        }
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setMessage(message)
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .setPositiveButton(getString(R.string.btn_sure), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (file != null) {
                            // 如果删的正是当前正在提词的文件，先下发切回主页指令，
                            // 让眼镜端停止提词显示，避免删除后眼镜仍上屏旧内容。
                            if (mServiceBound && mService != null
                                    && TextUtils.equals(mService.getRunningDocPath(),
                                    file.getAbsolutePath())) {
                                mService.setViewHome();
                            }
                            boolean ok = file.delete();
                            if (!ok) {
                                ToastUtil.toast(PrompterProActivity.this, getString(R.string.prompter_delete_failed));
                            }
                            if (mServiceBound && mService != null) {
                                mService.clearRunningDocPathIfMatch(file.getAbsolutePath());
                                mRunningDocPath = mService.getRunningDocPath();
                            }
                            refreshDocs();
                        }

                        VNFile vnFile = item.remoteFile;
                        if (vnFile == null && file != null) {
                            vnFile = buildLocalVnFile(file);
                        }
                        if (vnFile == null) return;

                        ToastUtil.toast(PrompterProActivity.this, getString(R.string.prompter_removing_remote));
                        VNFile finalVnFile = vnFile;
                        DeviceManager.getInstance().requestRemoveFile(finalVnFile, new VNCommonCallBack<Void>() {
                            @Override
                            public void onDelivered() {
                            }

                            @Override
                            public void onSuccess(Void unused) {
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        ToastUtil.toast(PrompterProActivity.this,
                                                getString(R.string.prompter_removed_remote, finalVnFile.getName()));
                                        refreshDocs();
                                    }
                                });
                            }

                            @Override
                            public void onError(int code, String msg) {
                                LogUtil.i("removeFile onError code=" + code + " msg=" + msg);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                    }
                                });
                            }
                        });
                    }
                })
                .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private static class DocItem {
        public File localFile;
        public VNFile remoteFile;
        public String name;
        public String previewLine;
        public String updateDate;
        public long localLastModified;

        private DocItem(File localFile, VNFile remoteFile, String name, String previewLine, String updateDate, long localLastModified) {
            this.localFile = localFile;
            this.remoteFile = remoteFile;
            this.name = name;
            this.previewLine = previewLine;
            this.updateDate = updateDate;
            this.localLastModified = localLastModified;
        }

        public static DocItem fromLocalFile(File file) {
            String name = file.getName();
            String line = PrompterProUtils.readFirstLineUtf8(file);
            String date = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date(file.lastModified()));
            return new DocItem(file, null, name, line, date, file.lastModified());
        }

        public static DocItem fromRemoteFile(VNFile remoteFile) {
            String name = remoteFile != null ? remoteFile.getName() : "";
            return new DocItem(null, remoteFile, name, "", "", 0L);
        }

        public void applyLocalFile(File file) {
            if (file == null) return;
            DocItem item = fromLocalFile(file);
            this.localFile = item.localFile;
            this.name = item.name;
            this.previewLine = item.previewLine;
            this.updateDate = item.updateDate;
            this.localLastModified = item.localLastModified;
        }

        public void applyRemoteFile(VNFile remoteFile) {
            this.remoteFile = remoteFile;
        }
    }

    private static class VNFileKey {
        final String name;
        final long crc32;

        VNFileKey(String name, long crc32) {
            this.name = name != null ? name : "";
            this.crc32 = crc32;
        }

        static VNFileKey from(@Nullable VNFile vnFile, @Nullable String fallbackName) {
            String name = vnFile != null && vnFile.getName() != null ? vnFile.getName() : (fallbackName != null ? fallbackName : "");
            long crc = -1L;
            if (vnFile != null && vnFile.getCrc32() != null) {
                crc = vnFile.getCrc32();
            }
            return new VNFileKey(name, crc);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof VNFileKey)) return false;
            VNFileKey that = (VNFileKey) o;
            if (crc32 != that.crc32) return false;
            return name.equals(that.name);
        }

        @Override
        public int hashCode() {
            int result = name.hashCode();
            result = 31 * result + (int) (crc32 ^ (crc32 >>> 32));
            return result;
        }
    }

    private class DocsAdapter extends RecyclerView.Adapter<DocsAdapter.VH> {

        @Override
        public VH onCreateViewHolder(ViewGroup parent, int viewType) {
            View root = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_prompter_pro_doc, parent, false);
            return new VH(root);
        }

        @Override
        public void onBindViewHolder(VH holder, int position) {
            DocItem item = mDocs.get(position);
            holder.nameTv.setText(item.name);
            holder.previewTv.setText(TextUtils.isEmpty(item.previewLine) ? getString(R.string.prompter_blank_placeholder) : item.previewLine);
            holder.dateTv.setText(item.updateDate);
            boolean hasLocal = item.localFile != null;
            boolean hasRemote = item.remoteFile != null;
            holder.phoneIv.setVisibility(hasLocal ? View.VISIBLE : View.GONE);
            holder.glassesIv.setVisibility(hasRemote ? View.VISIBLE : View.GONE);

            boolean running = mRunningDocPath != null && item.localFile != null && mRunningDocPath.equals(item.localFile.getAbsolutePath());
            holder.runningTv.setVisibility(running ? View.VISIBLE : View.GONE);
            holder.dividerV.setVisibility(position == getItemCount() - 1 ? View.GONE : View.VISIBLE);

            holder.itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (item.localFile == null) {
                        ToastUtil.toast(PrompterProActivity.this, getString(R.string.prompter_remote_only_file));
                        return;
                    }
                    String clickedPath = item.localFile.getAbsolutePath();
                    String runningPath = mRunningDocPath;
                    if (!TextUtils.isEmpty(runningPath)) {
                        if (TextUtils.equals(runningPath, clickedPath)) {
                            openLive(item.localFile);
                        } else {
                            ToastUtil.toast(PrompterProActivity.this, getString(R.string.prompter_another_prompting));
                        }
                        return;
                    }
                    openPreview(item.localFile);
                }
            });
            holder.itemView.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showDeleteDialog(item);
                    return true;
                }
            });
        }

        @Override
        public int getItemCount() {
            return mDocs.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final TextView nameTv;
            final ImageView phoneIv;
            final ImageView glassesIv;
            final TextView runningTv;
            final TextView previewTv;
            final TextView dateTv;
            final View dividerV;

            VH(View itemView) {
                super(itemView);
                this.nameTv = itemView.findViewById(R.id.tv_doc_name);
                this.phoneIv = itemView.findViewById(R.id.iv_doc_phone);
                this.glassesIv = itemView.findViewById(R.id.iv_doc_glasses);
                this.runningTv = itemView.findViewById(R.id.tv_doc_running);
                this.previewTv = itemView.findViewById(R.id.tv_doc_preview);
                this.dateTv = itemView.findViewById(R.id.tv_doc_date);
                this.dividerV = itemView.findViewById(R.id.v_divider);
            }
        }
    }
}
