package com.jueyuantech.glasses;

import android.app.Dialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.AssetManager;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.database.Cursor;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.ByteUtils;
import com.jueyuantech.glasses.util.ImageUtils;
import com.jueyuantech.glasses.device.H6ClientProvider;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.Utils;
import com.jueyuantech.venussdk.IVNFileUploadTask;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNUtils;
import com.jueyuantech.venussdk.bean.VNFile;
import com.jueyuantech.venussdk.bean.VNRomUsage;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jueyuantech.venussdk.listener.VNFileUploadListener;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.ext.gallery.GalleryExtClient;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.text.SimpleDateFormat;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.PopupMenu;
import android.view.MenuItem;

public class GalleryActivity extends VenusAppBaseActivity implements View.OnClickListener {

    private static final String vnDir = "/jyt_d/apps/gallery/images";
    private static final int REMOTE_FILE_MISSING_CODE = 14;
    private static final int UPLOAD_PKT_SIZE = 1024;

    private ImageView mBackIv;
    private ImageView mHelpIv;

    public static final String FOLDER_NAME = "VenusImage";
    private static final int REQUEST_CODE_PICK_IMAGE = 1001;
    private AssetManager assetManager;
    private File venusImageFolder;

    private ImageView mImportIv, mRefreshIv;
    @Nullable
    private GalleryExtClient galleryExtClient;
    @Nullable
    private volatile String pendingGallerySelectionKey;
    @Nullable
    private VNFileData pendingUploadFileData;
    private final GalleryExtClient.Listener galleryClientListener = new GalleryExtClient.Listener() {
        @Override
        public void onPayload(FABizPayload payload) {
        }
    };

    // 数据结构用于存储合并后的文件信息
    private Map<VNFileKey, VNFileData> mergedFileMap = new HashMap<>();

    // 自定义键类，用于唯一标识VNFile
    private static class VNFileKey {
        private String name;
        private long fileSize;

        public VNFileKey(String name, long fileSize) {
            this.name = name;
            this.fileSize = fileSize;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            VNFileKey that = (VNFileKey) o;
            return fileSize == that.fileSize &&
                    Objects.equals(name, that.name);
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, fileSize);
        }
    }

    // 值类，存储VNFile和可选的原File信息
    private static class VNFileData {
        private VNFile vnFile;
        private File originalFile; // 仅对本地文件有效，远程文件为null

        public VNFileData(VNFile vnFile, File originalFile) {
            this.vnFile = vnFile;
            this.originalFile = originalFile;
        }

        public VNFile getVnFile() {
            return vnFile;
        }

        public File getOriginalFile() {
            return originalFile;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_gallery);

        assetManager = getAssets();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);

        mImportIv = findViewById(R.id.iv_import);
        mImportIv.setOnClickListener(this);
        mRefreshIv = findViewById(R.id.iv_refresh);
        mRefreshIv.setOnClickListener(this);
        mHelpIv = findViewById(R.id.iv_help);
        mHelpIv.setOnClickListener(this);

        venusImageFolder = getExternalFilesDir(FOLDER_NAME);
    }

    @Override
    protected void onResume() {
        super.onResume();

        refresh();
    }

    @Override
    protected void onDestroy() {
        releaseH6GalleryClient();
        super.onDestroy();
    }

    @Override
    protected void notifyVenusEnter() {
        DeviceManager.getInstance().requestSetView(VNConstant.View.GALLERY,
                UserPromptHelper.createSetViewPromptCallback(this, "gallery.notifyVenusEnter"));
    }

    @Override
    protected void notifyVenusExit() {
        DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, null);
    }

    @Override
    protected void notifyExitFromVenus() {
        // do nothing
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                onBackPressed();
                break;
            case R.id.iv_refresh:
                refresh();
                break;
            case R.id.iv_import:
                showLoadDialog();
                break;
            case R.id.iv_help:
                showHelpMenu(v);
                break;
        }
    }

    private void refresh() {
        mergedFileMap.clear();
        fetchLocalFiles();
        fetchRemoteFiles();
    }

    private void showHelpMenu(View anchor) {
        PopupMenu popup = new PopupMenu(GalleryActivity.this, anchor);
        MenuItem clearItem = popup.getMenu().add(0, 1, 0, "清空设备目录");
        MenuItem usageItem = popup.getMenu().add(0, 2, 1, "查看设备存储空间");
        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                int id = item.getItemId();
                if (id == 1) {
                    clearDeviceFolder();
                    return true;
                } else if (id == 2) {
                    getDeviceRomUsage();
                    return true;
                }
                return false;
            }
        });
        popup.show();
    }

    private void clearDeviceFolder() {
        VNCommonCallBack<Void> callback = new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                LogUtil.i("clearFolder onDelivered");
            }

            @Override
            public void onSuccess(Void unused) {
                ToastUtil.toast(GalleryActivity.this, "clearFolder Success");
            }

            @Override
            public void onError(int code, String msg) {
                ToastUtil.toast(GalleryActivity.this, "clearFolder " + msg);
            }
        };
        if (isH6BoundDevice()) {
            DeviceManager.getInstance().requestClearFolder(vnDir, callback);
            return;
        }
        DeviceManager.getInstance().requestClearFolder(VNConstant.VNFile.Type.GALLERY, callback);
    }

    private void getDeviceRomUsage() {
        DeviceManager.getInstance().requestRomUsage(new VNCommonCallBack<VNRomUsage>() {
            @Override
            public void onDelivered() {
                LogUtil.i("getRomUsage onDelivered");
            }

            @Override
            public void onSuccess(VNRomUsage vnRomUsage) {
                ToastUtil.toast(GalleryActivity.this, "Get RomUsage Remaining : " + vnRomUsage.getRemaining());
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("getRomUsage onError code=" + code + ", msg=" + msg);
                ToastUtil.toast(GalleryActivity.this, "Get RomUsage " + msg);
            }
        });
    }

    private RecyclerView mGalleryRecyclerView;
    private GalleryAdapter mGalleryAdapter;
    private List<VNFileData> mGalleryFiles = new ArrayList<>();

    private void updateGalleryUI() {
        // 将合并后的数据转换为列表供Gallery使用
        mGalleryFiles.clear();
        mGalleryFiles.addAll(mergedFileMap.values());

        // 按文件名排序，让显示更有序
        Collections.sort(mGalleryFiles, new Comparator<VNFileData>() {
            @Override
            public int compare(VNFileData o1, VNFileData o2) {
                String name1 = o1.getVnFile() != null && o1.getVnFile().getName() != null ?
                        o1.getVnFile().getName() : "";
                String name2 = o2.getVnFile() != null && o2.getVnFile().getName() != null ?
                        o2.getVnFile().getName() : "";
                return name1.compareToIgnoreCase(name2);
            }
        });

        // 初始化RecyclerView（如果还没有初始化）
        if (mGalleryRecyclerView == null) {
            mGalleryRecyclerView = findViewById(R.id.recycler_view_gallery);
            if (mGalleryRecyclerView != null) {
                mGalleryRecyclerView.setLayoutManager(new LinearLayoutManager(this));
                mGalleryAdapter = new GalleryAdapter();
                mGalleryRecyclerView.setAdapter(mGalleryAdapter);
            }
        }

        // 更新适配器数据
        if (mGalleryAdapter != null) {
            mGalleryAdapter.notifyDataSetChanged();
        }
    }

    private void fetchLocalFiles() {
        venusImageFolder = getExternalFilesDir(FOLDER_NAME);
        File[] files = venusImageFolder.listFiles();
        if (files != null) {
            for (File file : files) {
                VNFile vnFile = initGalleryVNFile(file);
                if (vnFile != null && vnFile.getName() != null) {
                    // 创建键并添加到Map中 - 使用文件大小作为唯一标识
                    VNFileKey key = new VNFileKey(vnFile.getName(), file.length());
                    VNFileData data = new VNFileData(vnFile, file);
                    mergedFileMap.put(key, data);
                }
            }
        }
    }

    private void fetchRemoteFiles() {
        showProgressDialog("Loading");

        VNCommonCallBack<List<VNFile>> cb = new VNCommonCallBack<List<VNFile>>() {
            @Override
            public void onDelivered() {
                LogUtil.i("getFileList onDelivered");
            }

            @Override
            public void onSuccess(List<VNFile> list) {
                for (VNFile vnFile : list) {
                    if (vnFile != null && vnFile.getName() != null) {
                        // 使用文件大小作为唯一标识
                        VNFileKey key = new VNFileKey(vnFile.getName(), vnFile.getSize());
                        if (!mergedFileMap.containsKey(key)) {
                            // 远程文件没有原File信息，所以originalFile为null
                            VNFileData data = new VNFileData(vnFile, null);
                            mergedFileMap.put(key, data);
                        }
                    }
                }
                ToastUtil.toast(getApplicationContext(), "fetch remote file completed");
                dismissProgressDialog();
                updateGalleryUI();
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("getFileList onError code=" + code + ", msg=" + msg);
                ToastUtil.toast(getApplicationContext(), "fetch remote file " + msg);
                dismissProgressDialog();
                updateGalleryUI();
            }
        };

        if (isH6BoundDevice()) {
            DeviceManager.getInstance().requestFileList(vnDir, cb);
        } else {
            DeviceManager.getInstance().requestFileList(VNConstant.VNFile.Type.GALLERY, cb);
        }
    }

    private void showLoadDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("选择导入方式");
        builder.setItems(new CharSequence[]{"导入默认图片", "从手机中选择"}, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                switch (which) {
                    case 0:
                        // 导入默认图片
                        loadFromAsset();
                        break;
                    case 1:
                        // 从手机中选择图片
                        openGalleryPicker();
                        break;
                }
                dialog.dismiss();
            }
        });
        builder.setNegativeButton("取消", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                dialog.dismiss();
            }
        });
        builder.show();
    }

    private void openGalleryPicker() {
        // 打开系统图库选择图片
        Intent intent = new Intent(Intent.ACTION_PICK);
        intent.setType("image/*");
        startActivityForResult(intent, REQUEST_CODE_PICK_IMAGE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE_PICK_IMAGE && resultCode == RESULT_OK && data != null) {
            Uri selectedImageUri = data.getData();
            if (selectedImageUri != null) {
                // 处理选择的图片
                handleSelectedImage(selectedImageUri);
            }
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

    private void handleSelectedImage(Uri imageUri) {
        File outputFile = null;
        try {
            String originName = getFileNameFromUri(imageUri);
            if (originName == null || !originName.toLowerCase(Locale.ROOT).endsWith(".jpg")) {
                ToastUtil.toast(getApplicationContext(), "图片导入失败：仅支持jpg格式");
                return;
            }
            // 将选择的图片复制到应用目录
            InputStream inputStream = getContentResolver().openInputStream(imageUri);
            outputFile = new File(venusImageFolder, genImportFileName(imageUri));

            FileOutputStream outputStream = new FileOutputStream(outputFile);
            byte[] buffer = new byte[1024];
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, read);
            }
            outputStream.flush();
            outputStream.close();
            inputStream.close();

            File compressed = ImageUtils.compressImage(outputFile, 480, 480, 100L * 1024L);
            if (compressed == null) {
                if (outputFile.exists()) {
                    outputFile.delete();
                }
                ToastUtil.toast(getApplicationContext(), "图片导入失败：图片过大或压缩失败");
                return;
            }

            // 刷新图库
            refresh();
            ToastUtil.toast(getApplicationContext(), "图片导入成功");
        } catch (IOException e) {
            e.printStackTrace();
            if (outputFile != null && outputFile.exists()) {
                outputFile.delete();
            }
            ToastUtil.toast(getApplicationContext(), "图片导入失败");
        }
    }

    private String genImportFileName(Uri uri) {
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        String candidate = "import_" + ts + ".jpg";

        if (venusImageFolder == null) {
            return candidate;
        }

        File f = new File(venusImageFolder, candidate);
        if (!f.exists()) {
            return candidate;
        }

        for (int i = 1; i <= 99; i++) {
            String alt = "import_" + ts + "_" + i + ".jpg";
            if (!new File(venusImageFolder, alt).exists()) {
                return alt;
            }
        }
        return "import_" + ts + "_" + System.currentTimeMillis() + ".jpg";
    }

    private void loadFromAsset() {
        try {
            String[] imagesName = assetManager.list(FOLDER_NAME);
            for (String imageName : imagesName) {
                File imageFile = new File(venusImageFolder, imageName);
                imageFile.createNewFile();

                InputStream inputStream = assetManager.open(FOLDER_NAME + File.separator + imageName);
                FileOutputStream outputStream = new FileOutputStream(imageFile);
                byte[] buffer = new byte[1024];
                int read;
                while ((read = inputStream.read(buffer)) != -1) {
                    outputStream.write(buffer, 0, read);
                }
                outputStream.flush();
                outputStream.close();
                inputStream.close();

                ToastUtil.toast(getApplicationContext(), "Loaded");
                // 刷新图库
                refresh();
            }
        } catch (IOException e) {
            e.printStackTrace();
            ToastUtil.toast(getApplicationContext(), "Load Err");
        }
    }

    // RecyclerView适配器类
    private class GalleryAdapter extends RecyclerView.Adapter<GalleryAdapter.GalleryViewHolder> {

        @NonNull
        @Override
        public GalleryViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_gallery_file, parent, false);
            // 确保视图可点击（布局文件已经设置了，这里作为双重保障）
            view.setClickable(true);
            view.setFocusable(true);
            return new GalleryViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull GalleryViewHolder holder, int position) {
            VNFileData fileData = mGalleryFiles.get(position);
            VNFile vnFile = fileData.getVnFile();
            File originalFile = fileData.getOriginalFile();

            if (vnFile != null) {
                // 显示文件名
                String fileName = vnFile.getName() != null ? vnFile.getName() : "Unknown";
                holder.fileNameText.setText(fileName);

                // 显示CRC32
                holder.crcText.setText("CRC32: " + vnFile.getCrc32());

                // 显示文件大小 - 优先显示本地文件大小，没有则显示vnFile的大小
                long fileSize = 0;
                if (originalFile != null && originalFile.exists()) {
                    fileSize = originalFile.length();
                } else if (vnFile.getSize() != null) {
                    fileSize = vnFile.getSize();
                }
                holder.fileSizeText.setText("大小: " + Utils.formatFileSize(fileSize) + " (" + fileSize + " bytes)");

                // 如果有本地文件，显示缩略图
                if (originalFile != null && originalFile.exists()) {
                    // 显示本地文件缩略图
                    Bitmap thumbnail = createThumbnail(originalFile.getAbsolutePath());
                    if (thumbnail != null) {
                        holder.thumbnailImage.setImageBitmap(thumbnail);
                    } else {
                        holder.thumbnailImage.setImageResource(R.drawable.baseline_photo_size_select_actual_24);
                    }
                } else {
                    // 远程文件显示占位图
                    holder.thumbnailImage.setImageResource(R.drawable.baseline_text_snippet_24);
                }

                // 设置点击监听器
                holder.itemView.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        logFileInfo(fileData, position);
                        selectGalleryFile(fileData);
                    }
                });

                holder.itemView.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        showItemContextMenu(v, fileData);
                        return true;
                    }
                });
            }
        }

        @Override
        public int getItemCount() {
            return mGalleryFiles.size();
        }

        class GalleryViewHolder extends RecyclerView.ViewHolder {
            ImageView thumbnailImage;
            TextView fileNameText;
            TextView crcText;
            TextView fileSizeText;

            GalleryViewHolder(View itemView) {
                super(itemView);
                thumbnailImage = itemView.findViewById(R.id.iv_thumbnail);
                fileNameText = itemView.findViewById(R.id.tv_file_name);
                crcText = itemView.findViewById(R.id.tv_crc);
                fileSizeText = itemView.findViewById(R.id.tv_file_size);
            }
        }
    }

    private void showItemContextMenu(View anchor, VNFileData fileData) {
        File file = fileData.getOriginalFile();
        VNFile vnFile = fileData.getVnFile();

        PopupMenu popup = new PopupMenu(GalleryActivity.this, anchor);
        popup.getMenuInflater().inflate(R.menu.menu_gallery_item, popup.getMenu());

        MenuItem checkItem = popup.getMenu().findItem(R.id.action_check_local_file);
        if (checkItem != null) {
            checkItem.setVisible(file != null && file.exists());
        }
        MenuItem uploadItem = popup.getMenu().findItem(R.id.action_upload_to_device);
        if (uploadItem != null) {
            uploadItem.setVisible(file != null && file.exists());
        }

        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                int id = item.getItemId();
                if (id == R.id.action_check_local_file) {
                    onCheckLocalFile(file);
                    return true;
                } else if (id == R.id.action_remove_device_file) {
                    onRemoveDeviceFile(vnFile);
                    return true;
                } else if (id == R.id.action_upload_to_device) {
                    showUploadDialog(fileData);
                    return true;
                }
                return false;
            }
        });
        popup.show();
    }

    private void onCheckLocalFile(File file) {
        if (file == null || !file.exists()) {
            ToastUtil.toast(getApplicationContext(), "本地文件不存在");
            return;
        }
        LogUtil.d("Check file: " + file.getAbsolutePath());
        showProgressDialog("Checking...");

        VNCommonCallBack<Void> vnCommonCallBack = new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                LogUtil.i("isFileExist onDelivered");
            }

            @Override
            public void onSuccess(Void unused) {
                dismissProgressDialog();
                ToastUtil.toast(getApplicationContext(), "设备已存在该文件: " + file.getName());
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("isFileExist onError code=" + code + ", msg=" + msg);
                dismissProgressDialog();
                ToastUtil.toast(getApplicationContext(), "失败: " + file.getName() + " " + msg);
            }
        };

        if (isH6BoundDevice()) {
            DeviceManager.getInstance().requestIsFileExist(file, vnDir, vnCommonCallBack);
        } else {
            DeviceManager.getInstance().requestIsFileExist(file, VNConstant.VNFile.Type.GALLERY, vnCommonCallBack);
        }
    }

    private void selectGalleryFile(@Nullable VNFileData vnFileData) {
        if (vnFileData == null || vnFileData.vnFile == null) {
            ToastUtil.toast(GalleryActivity.this, "文件无效");
            return;
        }
        logFileInfo(vnFileData, -1);
        pendingGallerySelectionKey = buildGallerySelectionKey(vnFileData);
        File localFile = vnFileData.getOriginalFile();
        if (localFile == null || !localFile.exists()) {
            setGalleryFile(vnFileData);
            return;
        }
        checkRemoteGalleryFileAndSelect(vnFileData, localFile);
    }

    private void checkRemoteGalleryFileAndSelect(@NonNull VNFileData vnFileData, @NonNull File localFile) {
        VNCommonCallBack<Void> callback = new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                if (!isPendingGallerySelection(vnFileData)) {
                    return;
                }
                LogUtil.i("selectGalleryFile remoteCheck success file=" + localFile.getAbsolutePath() + " action=setGalleryFile");
                setGalleryFile(vnFileData);
            }

            @Override
            public void onError(int code, String msg) {
                if (!isPendingGallerySelection(vnFileData)) {
                    return;
                }
                boolean remoteMissing = isRemoteFileMissing(code, msg);
                LogUtil.i("selectGalleryFile remoteCheck error file=" + localFile.getAbsolutePath()
                        + " code=" + code + " msg=" + msg
                        + " reason=" + (remoteMissing ? "missing" : "check_failed"));
                if (remoteMissing) {
                    showUploadDialog(vnFileData);
                    return;
                }
                ToastUtil.toast(GalleryActivity.this, "检查设备文件失败: " + (msg == null ? "" : msg));
            }
        };
        if (isH6BoundDevice()) {
            DeviceManager.getInstance().requestIsFileExist(localFile, vnDir, callback);
        } else {
            DeviceManager.getInstance().requestIsFileExist(localFile, VNConstant.VNFile.Type.GALLERY, callback);
        }
    }

    private void onRemoveDeviceFile(VNFile vnFile) {
        if (vnFile == null || vnFile.getName() == null) {
            ToastUtil.toast(getApplicationContext(), "无法定位设备文件");
            return;
        }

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
                refresh();
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("removeFile onError code=" + code + ", msg=" + msg);
                dismissProgressDialog();
                ToastUtil.toast(getApplicationContext(), "移除失败: " + vnFile.getName() + " " + msg);
            }
        });
    }

    private void logFileInfo(VNFileData fileData, int position) {
        StringBuilder logBuilder = new StringBuilder();
        logBuilder.append("=== Gallery Item Clicked ===\n");
        logBuilder.append("Position: ").append(position).append("\n");

        VNFile vnFile = fileData.getVnFile();
        if (vnFile != null) {
            logBuilder.append("VNFile Information:\n");
            logBuilder.append("  Name: ").append(vnFile.getName() != null ? vnFile.getName() : "null").append("\n");
            logBuilder.append("  CRC32: ").append(vnFile.getCrc32()).append("\n");
            logBuilder.append("  Dir: ").append(vnFile.getDir() != null ? vnFile.getDir() : "null").append("\n");
            logBuilder.append("  Size: ").append(vnFile.getSize() != null ? vnFile.getSize() : "null").append("\n");
        }

        File originalFile = fileData.getOriginalFile();
        if (originalFile != null) {
            logBuilder.append("Original File Information:\n");
            logBuilder.append("  Exists: ").append(originalFile.exists()).append("\n");
            logBuilder.append("  AbsolutePath: ").append(originalFile.getAbsolutePath()).append("\n");
            logBuilder.append("  Name: ").append(originalFile.getName()).append("\n");
            logBuilder.append("  Size: ").append(originalFile.length()).append(" bytes\n");
        } else {
            logBuilder.append("Original File: null (remote file)\n");
        }

        logBuilder.append("===========================");
        LogUtil.d(logBuilder.toString());
    }

    private Bitmap createThumbnail(String imagePath) {
        try {
            // 使用BitmapFactory.Options来压缩图片，避免内存溢出
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(imagePath, options);

            // 计算缩放比例，这里缩放到100x100像素左右
            int scaleFactor = Math.max(options.outWidth / 100, options.outHeight / 100);
            if (scaleFactor < 1) scaleFactor = 1;

            options.inJustDecodeBounds = false;
            options.inSampleSize = scaleFactor;

            return BitmapFactory.decodeFile(imagePath, options);
        } catch (Exception e) {
            e.printStackTrace();
            return null;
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

    private void setGalleryFile(VNFileData vnFileData) {
        if (vnFileData == null || vnFileData.vnFile == null) {
            ToastUtil.toast(GalleryActivity.this, "文件无效");
            return;
        }
        if (isH6BoundDevice()) {
            setH6GalleryFile(vnFileData);
            return;
        }
        setH3GalleryFile(vnFileData);
    }

    private void setH3GalleryFile(@NonNull VNFileData vnFileData) {
        VNCommon.setGalleryFile(vnFileData.vnFile, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                LogUtil.i("setGalleryFile onDelivered");
            }

            @Override
            public void onSuccess(Void unused) {
                ToastUtil.toast(GalleryActivity.this, "onSuccess");
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("setGalleryFile onError code=" + code + ", msg=" + msg);
                ToastUtil.toast(GalleryActivity.this, "Failed " + msg);
                if (shouldOfferUpload(vnFileData, code, msg)) {
                    showUploadDialog(vnFileData);
                }
            }
        });
    }

    private void setH6GalleryFile(@NonNull VNFileData vnFileData) {
        GalleryExtClient client = getGalleryExtClient();
        if (client == null) {
            ToastUtil.toast(GalleryActivity.this, "H6 gallery client unavailable");
            return;
        }
        client.sendSetGalleryFile(vnFileData.vnFile, new GalleryExtClient.RequestCallback<Object>() {
            @Override
            public void onSuccess(@Nullable Object data) {
                ToastUtil.toast(GalleryActivity.this, "onSuccess");
            }

            @Override
            public void onError(int code, String message) {
                LogUtil.i("setGalleryFile onError code=" + code + ", msg=" + message);
                ToastUtil.toast(GalleryActivity.this, "Failed " + message);
                if (shouldOfferUpload(vnFileData, code, message)) {
                    showUploadDialog(vnFileData);
                }
            }
        });
    }

    private IVNFileUploadTask vnFileUploadTask;

    private void uploadFile(VNFileData vnFileData) {
        // 校验本地文件是否可用
        File localFile = vnFileData != null ? vnFileData.getOriginalFile() : null;
        if (localFile == null || !localFile.exists()) {
            ToastUtil.toast(GalleryActivity.this, "本地文件不存在或已删除，无法上传");
            return;
        }
        pendingUploadFileData = vnFileData;
        if (isH6BoundDevice()) {
            uploadFileToH6Device(vnFileData, localFile);
            return;
        }
        uploadFileToH3Device(vnFileData, localFile);
    }

    private void uploadFileToH3Device(@NonNull VNFileData vnFileData, @NonNull File localFile) {
        vnFileUploadTask = VNCommon.createFileTransferTask();
        VNFileUploadListener listener = new VNFileUploadListener() {
            @Override
            public void onError(int i, String s) {
                LogUtil.i("i " + i + " s " + s);
                setH6UploadProgressVisible(0);
                showRetryDialog();
            }

            @Override
            public void onComplete() {
                setH6UploadProgressVisible(0);
                dismissProgressDialog();
                pendingUploadFileData = null;
                ToastUtil.toast(GalleryActivity.this, "Finish");
                if (isPendingGallerySelection(vnFileData)) {
                    setGalleryFile(vnFileData);
                }
            }

            @Override
            public void onProgress(int cur, int total) {
                LogUtil.i(cur + "/" + total);
                showProgressDialog(cur + "/" + total);
            }
        };
        vnFileUploadTask.init(localFile, VNConstant.VNFile.Type.GALLERY, listener);
        vnFileUploadTask.start();
    }

    private void uploadFileToH6Device(@NonNull VNFileData vnFileData, @NonNull File localFile) {
        setH6UploadProgressVisible(1);
        showProgressDialog("0/0");
        VNFile vnFile = initGalleryVNFile(localFile);
        if (vnFile == null) {
            setH6UploadProgressVisible(0);
            dismissProgressDialog();
            ToastUtil.toast(GalleryActivity.this, "初始化上传文件失败");
            return;
        }
        int pktCount = getUploadPktCount(localFile);
        if (pktCount <= 0) {
            setH6UploadProgressVisible(0);
            dismissProgressDialog();
            ToastUtil.toast(GalleryActivity.this, "上传文件为空");
            return;
        }
        uploadH6FilePkt(vnFileData, localFile, vnFile, pktCount, 0);
    }

    private void uploadH6FilePkt(@NonNull VNFileData vnFileData,
                                 @NonNull File localFile,
                                 @NonNull VNFile vnFile,
                                 int pktCount,
                                 int pktIndex) {
        int start = UPLOAD_PKT_SIZE * pktIndex;
        int len = (int) Math.min(UPLOAD_PKT_SIZE, localFile.length() - start);
        byte[] pktData = getUploadPktFromFile(localFile, start, len);
        if (pktData == null || pktData.length == 0) {
            finishH6UploadWithError("读取上传分包失败");
            return;
        }
        vnFile.setPkt(buildUploadPktBean(pktCount, pktIndex + 1, pktData));
        showProgressDialog((pktIndex + 1) + "/" + pktCount);
        DeviceManager.getInstance().requestWriteFile(vnFile, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                int nextPktIndex = pktIndex + 1;
                if (nextPktIndex < pktCount) {
                    uploadH6FilePkt(vnFileData, localFile, vnFile, pktCount, nextPktIndex);
                    return;
                }
                finishH6UploadWithSuccess(vnFileData);
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("uploadH6File error code=" + code + ", msg=" + msg);
                finishH6UploadWithError(msg);
            }
        });
    }

    private void finishH6UploadWithSuccess(@NonNull VNFileData vnFileData) {
        setH6UploadProgressVisible(0);
        dismissProgressDialog();
        pendingUploadFileData = null;
        ToastUtil.toast(GalleryActivity.this, "Finish");
        if (isPendingGallerySelection(vnFileData)) {
            setGalleryFile(vnFileData);
        }
    }

    private void finishH6UploadWithError(@Nullable String msg) {
        setH6UploadProgressVisible(0);
        dismissProgressDialog();
        showRetryDialog();
        if (msg != null && !msg.isEmpty()) {
            ToastUtil.toast(GalleryActivity.this, "上传失败: " + msg);
        }
    }

    private void showRetryDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setMessage("Failed, retry?");
        builder.setNegativeButton(R.string.btn_cancel, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                setH6UploadProgressVisible(0);
                dismissProgressDialog();
            }
        });
        builder.setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (pendingUploadFileData != null) {
                    uploadFile(pendingUploadFileData);
                    return;
                }
                if (null != vnFileUploadTask) {
                    vnFileUploadTask.retry();
                    setH6UploadProgressVisible(1);
                }
            }
        });

        Dialog mAlertDialog = builder.create();
        mAlertDialog.show();
        if (mAlertDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = mAlertDialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8; // 宽度，可根据屏幕宽度进行计算
            lp.gravity = Gravity.CENTER;
            mAlertDialog.getWindow().setAttributes(lp);
        }
    }

    private void showUploadDialog(VNFileData vnFileData) {
        // 如果没有本地文件或文件不存在，则不弹出上传框，直接提示
        File original = vnFileData != null ? vnFileData.getOriginalFile() : null;
        if (original == null || !original.exists()) {
            ToastUtil.toast(GalleryActivity.this, "本地文件不存在或已删除，无法上传");
            return;
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Upload");
        builder.setMessage(original.getName());
        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                pendingGallerySelectionKey = buildGallerySelectionKey(vnFileData);
                uploadFile(vnFileData);
            }
        });

        Dialog mAlertDialog = builder.create();
        mAlertDialog.show();
        if (mAlertDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = mAlertDialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8; // 宽度，可根据屏幕宽度进行计算
            lp.gravity = Gravity.CENTER;
            mAlertDialog.getWindow().setAttributes(lp);
        }
    }

    private boolean isH6BoundDevice() {
        return DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6;
    }

    @Nullable
    private String buildGallerySelectionKey(@Nullable VNFileData vnFileData) {
        if (vnFileData == null) {
            return null;
        }
        File originalFile = vnFileData.getOriginalFile();
        if (originalFile != null) {
            return originalFile.getAbsolutePath();
        }
        VNFile vnFile = vnFileData.getVnFile();
        if (vnFile == null) {
            return null;
        }
        return String.valueOf(vnFile.getName()) + "|" + String.valueOf(vnFile.getSize());
    }

    private boolean isPendingGallerySelection(@Nullable VNFileData vnFileData) {
        String key = buildGallerySelectionKey(vnFileData);
        return key != null && key.equals(pendingGallerySelectionKey);
    }

    private boolean isRemoteFileMissing(int code, @Nullable String msg) {
        if (code == REMOTE_FILE_MISSING_CODE) {
            return true;
        }
        if (msg == null || msg.isEmpty()) {
            return false;
        }
        return msg.toLowerCase(Locale.ROOT).contains("file not exist");
    }

    private boolean shouldOfferUpload(@Nullable VNFileData vnFileData, int code, @Nullable String msg) {
        if (vnFileData == null) {
            return false;
        }
        File originalFile = vnFileData.getOriginalFile();
        if (originalFile == null || !originalFile.exists()) {
            return false;
        }
        return isRemoteFileMissing(code, msg);
    }

    private int getUploadPktCount(@NonNull File file) {
        long fileSize = file.length();
        int count = (int) (fileSize / UPLOAD_PKT_SIZE);
        if (fileSize % UPLOAD_PKT_SIZE != 0) {
            count++;
        }
        return count;
    }

    @Nullable
    private byte[] getUploadPktFromFile(@NonNull File file, int start, int len) {
        try {
            RandomAccessFile accessFile = new RandomAccessFile(file, "r");
            if (len > accessFile.length() - start) {
                accessFile.close();
                return null;
            }
            byte[] data = new byte[len];
            accessFile.seek(start);
            accessFile.readFully(data);
            accessFile.close();
            return data;
        } catch (FileNotFoundException e) {
            LogUtil.i("upload pkt file not found " + e.getMessage());
        } catch (IOException e) {
            LogUtil.i("upload pkt io error " + e.getMessage());
        }
        return null;
    }

    @NonNull
    private VNFile.PktBean buildUploadPktBean(int totalPkt, int curPkt, @NonNull byte[] data) {
        VNFile.PktBean pktBean = new VNFile.PktBean();
        pktBean.setTotal(totalPkt);
        pktBean.setCur(curPkt);
        pktBean.setCrc32((long) ByteUtils.getCRC16CCITT(data));
        pktBean.setRaw(null);
        pktBean.setBytes(data);
        return pktBean;
    }

    @Nullable
    private VNFile initGalleryVNFile(@NonNull File file) {
        if (isH6BoundDevice()) {
            return VNUtils.initVNFile(file, vnDir);
        }
        return VNUtils.initVNFile(file, VNConstant.VNFile.Type.GALLERY);
    }

    @Nullable
    private GalleryExtClient getGalleryExtClient() {
        if (galleryExtClient != null && galleryExtClient.isRegistered()) {
            return galleryExtClient;
        }
        galleryExtClient = H6ClientProvider.getInstance().getGalleryClient(galleryClientListener);
        return galleryExtClient;
    }

    private void releaseH6GalleryClient() {
        if (galleryExtClient == null) {
            return;
        }
        H6ClientProvider.getInstance().releaseGalleryClient(galleryExtClient);
        galleryExtClient = null;
    }

    private void setH6UploadProgressVisible(int visible) {
        if (!isH6BoundDevice()) {
            return;
        }
        DeviceManager.getInstance().requestSetUploadProgressVisible(visible, null);
    }
}
