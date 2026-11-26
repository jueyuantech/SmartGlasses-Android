package com.jueyuantech.glasses;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.widget.AppCompatAutoCompleteTextView;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

public class FeedbackActivity extends AppCompatActivity implements View.OnClickListener {
    private static final int MAX_FEEDBACK_CONTENT_LENGTH = 500;
    /** 手机号校验：11 位大陆手机号 */
    private static final Pattern PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");
    /** 邮箱校验：常规邮箱格式 */
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    /** 日志附件大小上限（约 10MB），超过则静默跳过 */
    private static final long MAX_LOG_SIZE_BYTES = 10L * 1024 * 1024;
    /** 日志附件打包的最大会话数量（取最近的会话） */
    private static final int MAX_LOG_SESSIONS_FOR_UPLOAD = 1;
    /** 图片附件最大数量 */
    private static final int MAX_IMAGE_COUNT = 5;
    /** 单张图片压缩后的大小上限（300KB） */
    private static final long MAX_IMAGE_SIZE_BYTES = 300L * 1024L;
    /** 压缩时图片最长边的上限，用于控制体积 */
    private static final int MAX_IMAGE_LONG_SIDE = 1920;
    /** 缩略图解码的最长边（像素），用于列表展示 */
    private static final int THUMBNAIL_LONG_SIDE = 240;
    /** 图片网格列数 */
    private static final int IMAGE_GRID_COLUMNS = 4;
    /** 图片网格间距（dp） */
    private static final int IMAGE_GRID_GAP_DP = 6;
    /** 问题类型下拉项与对应 category 值：问题反馈=2 功能建议=1 咨询=3 其他=0 */
    private static final int[] PROBLEM_TYPE_CATEGORIES = {2, 1, 3, 0};
    private ImageView mBackIv;
    private EditText mContentEt;
    private TextView mContentCountTv;
    private Button mCommitBtn;
    private EditText mContactEt;
    private ImageView mContactToggleIv;
    private AppCompatAutoCompleteTextView mProblemTypeActv;
    private LinearLayout mImageGrid;

    /** 已选图片附件（压缩文件 + 缩略图） */
    private final List<ImageItem> mImageItems = new ArrayList<>();
    /** 问题类型下拉的展示文案，与 PROBLEM_TYPE_CATEGORIES 顺序一致 */
    private String[] mProblemTypeLabels;
    /** 当前联系方式是否为邮箱（false 为手机号） */
    private boolean mEmailContact = false;

    private final ActivityResultLauncher<String> mPickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::onImagePicked);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_feedback);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);

        mContentEt = findViewById(R.id.et_content);
        mContentCountTv = findViewById(R.id.tv_content_count);
        mCommitBtn = findViewById(R.id.btn_commit);
        mCommitBtn.setOnClickListener(this);
        mContactEt = findViewById(R.id.et_contact);
        mContactToggleIv = findViewById(R.id.iv_contact_toggle);
        mContactToggleIv.setOnClickListener(this);
        mProblemTypeActv = findViewById(R.id.actv_problem_type);
        // 非编辑型下拉：点击整行即展开选项
        mProblemTypeActv.setOnClickListener(v -> mProblemTypeActv.showDropDown());
        mImageGrid = findViewById(R.id.ll_image_grid);

        setupProblemTypeDropdown();
        updateContactTypeUi();

        mContentEt.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_FEEDBACK_CONTENT_LENGTH)});
        mContentEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {

            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateContentCount(s == null ? 0 : s.length());
            }

            @Override
            public void afterTextChanged(Editable s) {

            }
        });
        updateContentCount(mContentEt.getText() == null ? 0 : mContentEt.getText().length());

        renderImageGrid();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                onBackPressed();
                break;
            case R.id.btn_commit:
                commit();
                break;
            case R.id.iv_contact_toggle:
                toggleContactType();
                break;
        }
    }

    /** 初始化问题类型下拉框，默认选中「问题反馈」 */
    private void setupProblemTypeDropdown() {
        mProblemTypeLabels = new String[]{
                getString(R.string.feedback_problem_type_bug),
                getString(R.string.feedback_problem_type_suggestion),
                getString(R.string.feedback_problem_type_consult),
                getString(R.string.feedback_problem_type_other)
        };
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, mProblemTypeLabels);
        mProblemTypeActv.setAdapter(adapter);
        // 仅可选择，禁止手动编辑文本
        mProblemTypeActv.setKeyListener(null);
        mProblemTypeActv.setText(mProblemTypeLabels[0], false);
    }

    /** 切换联系方式类型（手机号 / 邮箱），切换后清空已输入内容 */
    private void toggleContactType() {
        mEmailContact = !mEmailContact;
        mContactEt.setText("");
        updateContactTypeUi();
    }

    private void updateContactTypeUi() {
        if (mEmailContact) {
            mContactToggleIv.setImageResource(R.drawable.baseline_email_24);
            mContactEt.setHint(R.string.hint_feedback_email);
            mContactEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        } else {
            mContactToggleIv.setImageResource(R.drawable.baseline_phone_iphone_24);
            mContactEt.setHint(R.string.hint_feedback_phone);
            mContactEt.setInputType(InputType.TYPE_CLASS_PHONE);
        }
        mContactEt.setSingleLine(true);
    }

    /** 按当前联系方式类型校验格式：手机号 / 邮箱 */
    private boolean isValidContact(String contact) {
        if (TextUtils.isEmpty(contact)) {
            return false;
        }
        return mEmailContact
                ? EMAIL_PATTERN.matcher(contact).matches()
                : PHONE_PATTERN.matcher(contact).matches();
    }

    private void commit() {
        String rawContent = mContentEt.getEditableText() == null ? "" : mContentEt.getEditableText().toString();
        String contact = mContactEt.getEditableText() == null ? "" : mContactEt.getEditableText().toString().trim();
        if (TextUtils.isEmpty(rawContent.trim())) {
            ToastUtil.toast(FeedbackActivity.this, getString(R.string.feedback_content_empty));
            return;
        }
        if (TextUtils.isEmpty(contact)) {
            ToastUtil.toast(FeedbackActivity.this, getString(R.string.feedback_contact_empty));
            return;
        }
        if (!isValidContact(contact)) {
            ToastUtil.toast(FeedbackActivity.this, getString(mEmailContact
                    ? R.string.feedback_contact_invalid_email
                    : R.string.feedback_contact_invalid_phone));
            return;
        }
        if (!UserPromptHelper.ensureNetworkAvailable(this, "feedback.commit")) {
            return;
        }

        mCommitBtn.setEnabled(false);
        mCommitBtn.setText(R.string.feedback_committing);

        // TODO backend service
    }

    private void onImagePicked(Uri uri) {
        if (uri == null) {
            return;
        }
        new Thread(() -> {
            File compressed = compressImageToCache(uri);
            Bitmap thumbnail = compressed == null ? null : decodeThumbnail(compressed);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (compressed == null) {
                    ToastUtil.toast(FeedbackActivity.this, getString(R.string.feedback_image_pick_failed));
                    return;
                }
                if (mImageItems.size() >= MAX_IMAGE_COUNT) {
                    deleteQuietly(compressed);
                    ToastUtil.toast(FeedbackActivity.this, getString(R.string.feedback_image_max_reached));
                    return;
                }
                mImageItems.add(new ImageItem(compressed, thumbnail));
                renderImageGrid();
            });
        }).start();
    }

    /** 将所选图片压缩后写入缓存目录，确保单张不超过 300KB */
    private File compressImageToCache(Uri uri) {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            // 1. 仅读取尺寸，计算采样率，避免直接解码原图导致 OOM
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return null;
            }
            BitmapFactory.decodeStream(in, null, bounds);
            closeQuietly(in);
            in = null;
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                LogUtil.e("compress invalid bounds");
                return null;
            }

            // 2. 按采样率解码，控制解码后图片的尺寸
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_IMAGE_LONG_SIDE);
            in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return null;
            }
            Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
            closeQuietly(in);
            in = null;
            if (bitmap == null) {
                return null;
            }

            File dir = new File(getCacheDir(), "feedback_attachments");
            if (!dir.exists() && !dir.mkdirs()) {
                bitmap.recycle();
                return null;
            }
            String name = resolveDisplayName(uri);
            if (TextUtils.isEmpty(name)) {
                name = "feedback_" + System.currentTimeMillis();
            }
            File dest = new File(dir, stripExtension(name) + ".jpg");

            // 3. 逐步降低 JPEG 质量，直到低于 300KB
            int quality = 90;
            while (true) {
                out = new FileOutputStream(dest);
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out);
                out.flush();
                closeQuietly(out);
                out = null;
                if (dest.length() <= MAX_IMAGE_SIZE_BYTES || quality <= 20) {
                    break;
                }
                quality -= 10;
            }
            bitmap.recycle();
            boolean withinLimit = dest.length() <= MAX_IMAGE_SIZE_BYTES;
            return withinLimit ? dest : null;
        } catch (Exception | OutOfMemoryError e) {
            LogUtil.e("compressImageToCache error " + e.getMessage());
            return null;
        } finally {
            closeQuietly(in);
            closeQuietly(out);
        }
    }

    /** 解码用于列表展示的小缩略图 */
    private Bitmap decodeThumbnail(File file) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, THUMBNAIL_LONG_SIDE);
            return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (Exception | OutOfMemoryError e) {
            LogUtil.e("decodeThumbnail error " + e.getMessage());
            return null;
        }
    }

    /** 计算采样率，使解码后图片最长边不超过 maxLongSide */
    private int computeSampleSize(int width, int height, int maxLongSide) {
        if (width <= 0 || height <= 0) {
            return 1;
        }
        int longSide = Math.max(width, height);
        int sampleSize = 1;
        while (longSide / sampleSize > maxLongSide) {
            sampleSize *= 2;
        }
        return sampleSize;
    }

    /** 去掉文件扩展名 */
    private String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private String resolveDisplayName(Uri uri) {
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (nameIndex != -1) {
                        return cursor.getString(nameIndex);
                    }
                }
            } catch (Exception e) {
                LogUtil.e("resolveDisplayName error " + e.getMessage());
            }
        }
        return uri.getLastPathSegment();
    }

    /** 重建图片方框网格：已选图片为缩略图 + 删除角标，尾部保留一个「＋」占位框 */
    private void renderImageGrid() {
        mImageGrid.removeAllViews();
        int gap = dp(IMAGE_GRID_GAP_DP);
        int available = getResources().getDisplayMetrics().widthPixels - dp(20) * 2;
        int cellSize = Math.max(dp(60), (available - gap * (IMAGE_GRID_COLUMNS - 1)) / IMAGE_GRID_COLUMNS);

        int totalCells = mImageItems.size() + (mImageItems.size() < MAX_IMAGE_COUNT ? 1 : 0);
        int rowCount = (totalCells + IMAGE_GRID_COLUMNS - 1) / IMAGE_GRID_COLUMNS;

        int cellIndex = 0;
        for (int rowIndex = 0; rowIndex < rowCount; rowIndex++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (rowIndex < rowCount - 1) {
                rowLp.bottomMargin = gap;
            }
            row.setLayoutParams(rowLp);

            for (int column = 0; column < IMAGE_GRID_COLUMNS && cellIndex < totalCells; column++, cellIndex++) {
                View cellView = cellIndex < mImageItems.size()
                        ? createImageCell(mImageItems.get(cellIndex), cellSize)
                        : createAddCell();
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(cellSize, cellSize);
                if (column < IMAGE_GRID_COLUMNS - 1) {
                    cellLp.rightMargin = gap;
                }
                cellView.setLayoutParams(cellLp);
                row.addView(cellView);
            }
            mImageGrid.addView(row);
        }
    }

    private View createImageCell(final ImageItem item, int cellSize) {
        FrameLayout cell = new FrameLayout(this);

        ImageView thumbnail = new ImageView(this);
        thumbnail.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbnail.setBackgroundResource(R.drawable.bg_et_input);
        thumbnail.setClipToOutline(true);
        if (item.thumbnail != null) {
            thumbnail.setImageBitmap(item.thumbnail);
        }
        cell.addView(thumbnail);

        ImageView closeIv = new ImageView(this);
        int closeSize = dp(20);
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(closeSize, closeSize);
        closeLp.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
        int closeMargin = dp(2);
        closeLp.topMargin = closeMargin;
        closeLp.rightMargin = closeMargin;
        closeIv.setLayoutParams(closeLp);
        closeIv.setBackgroundResource(R.drawable.bg_feedback_thumb_close);
        closeIv.setPadding(dp(2), dp(2), dp(2), dp(2));
        closeIv.setImageResource(R.drawable.baseline_close_24);
        closeIv.setContentDescription(getString(R.string.feedback_image_remove));
        closeIv.setOnClickListener(v -> {
            mImageItems.remove(item);
            deleteQuietly(item.file);
            renderImageGrid();
        });
        cell.addView(closeIv);
        return cell;
    }

    private View createAddCell() {
        FrameLayout cell = new FrameLayout(this);
        cell.setBackgroundResource(R.drawable.bg_feedback_image_add);

        ImageView icon = new ImageView(this);
        int iconSize = dp(24);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(iconSize, iconSize);
        iconLp.gravity = android.view.Gravity.CENTER;
        icon.setLayoutParams(iconLp);
        icon.setImageResource(R.drawable.baseline_add_24);
        cell.addView(icon);

        cell.setOnClickListener(v -> {
            if (mImageItems.size() >= MAX_IMAGE_COUNT) {
                ToastUtil.toast(FeedbackActivity.this, getString(R.string.feedback_image_max_reached));
                return;
            }
            mPickImageLauncher.launch("image/*");
        });
        return cell;
    }

    private void deleteQuietly(File file) {
        if (file != null && file.exists() && !file.delete()) {
            LogUtil.w("failed to delete feedback attachment");
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (Exception ignored) {
        }
    }

    private void updateContentCount(int count) {
        mContentCountTv.setText(getString(R.string.feedback_content_count_format, count, MAX_FEEDBACK_CONTENT_LENGTH));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // 退出时清理未提交的图片缓存文件
        for (ImageItem item : mImageItems) {
            deleteQuietly(item.file);
        }
        mImageItems.clear();
    }

    /** 已选图片：压缩后的文件与其缩略图 */
    private static final class ImageItem {
        final File file;
        final Bitmap thumbnail;

        ImageItem(File file, Bitmap thumbnail) {
            this.file = file;
            this.thumbnail = thumbnail;
        }
    }
}
