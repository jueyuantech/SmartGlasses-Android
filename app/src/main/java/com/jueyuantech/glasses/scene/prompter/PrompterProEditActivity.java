package com.jueyuantech.glasses.scene.prompter;

import android.content.DialogInterface;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.util.ToastUtil;

import java.io.File;
import java.util.Locale;

public class PrompterProEditActivity extends AppCompatActivity implements View.OnClickListener {

    private static final String EXTRA_FILE_PATH = "extra_file_path";
    private static final String PROMPTER_DIR_NAME = "VenusPrompter";

    private ImageView mBackIv;
    private ImageView mSettingsIv;
    private EditText mDocNameEt;
    private EditText mContentEt;

    private File mPrompterDir;
    private File mEditingFile;
    private String mInitialName = "";
    private String mInitialContent = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_prompter_pro_edit);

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

        mDocNameEt = findViewById(R.id.et_edit_doc_name);
        mContentEt = findViewById(R.id.et_edit_content);

        String path = getIntent() != null ? getIntent().getStringExtra(EXTRA_FILE_PATH) : null;
        if (!TextUtils.isEmpty(path)) {
            mEditingFile = new File(path);
        }
        loadEditingFile();
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.iv_back) {
            handleBack();
            return;
        }
        if (id == R.id.iv_settings) {
            startActivity(new Intent(this, PrompterProSettingsActivity.class));
            return;
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    private void handleBack() {
        if (!isDirty()) {
            setResult(RESULT_CANCELED);
            finish();
            return;
        }

        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setMessage(getString(R.string.prompter_keep_editing_message))
                .setNegativeButton(getString(R.string.btn_cancel), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        setResult(RESULT_CANCELED);
                        finish();
                    }
                })
                .setPositiveButton(getString(R.string.btn_sure), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        File saved = saveDoc();
                        if (saved != null) {
                            Intent data = new Intent();
                            data.putExtra(EXTRA_FILE_PATH, saved.getAbsolutePath());
                            setResult(RESULT_OK, data);
                            finish();
                            return;
                        }
                        setResult(RESULT_CANCELED);
                        finish();
                    }
                })
                .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void loadEditingFile() {
        if (mEditingFile == null) {
            mInitialName = "";
            mInitialContent = "";
            mDocNameEt.setText("");
            mContentEt.setText("");
            return;
        }
        if (!mEditingFile.exists()) {
            ToastUtil.toast(this, getString(R.string.prompter_file_load_err_2));
            mEditingFile = null;
            mInitialName = "";
            mInitialContent = "";
            mDocNameEt.setText("");
            mContentEt.setText("");
            return;
        }
        String name = mEditingFile.getName();
        String content = PrompterProUtils.readUtf8Text(mEditingFile);
        if (content == null) content = "";
        mInitialName = name;
        mInitialContent = content;
        mDocNameEt.setText(name);
        mContentEt.setText(content);
    }

    private boolean isDirty() {
        String curName = PrompterProUtils.safeTrim(mDocNameEt.getText() != null ? mDocNameEt.getText().toString() : "");
        String curContent = mContentEt.getText() != null ? mContentEt.getText().toString() : "";
        return !TextUtils.equals(curName, mInitialName) || !TextUtils.equals(curContent, mInitialContent);
    }

    private File saveDoc() {
        if (mPrompterDir == null) return null;
        String nameInput = PrompterProUtils.safeTrim(mDocNameEt.getText() != null ? mDocNameEt.getText().toString() : "");
        String content = mContentEt.getText() != null ? mContentEt.getText().toString() : "";

        String safeName = PrompterProUtils.sanitizeFileName(nameInput);
        if (TextUtils.isEmpty(safeName)) {
            safeName = PrompterProUtils.generateDefaultFileName();
        }
        if (!safeName.toLowerCase(Locale.ROOT).endsWith(".txt")) {
            safeName = safeName + ".txt";
        }

        File target = new File(mPrompterDir, safeName);
        if (mEditingFile != null) {
            if (!mEditingFile.getAbsolutePath().equalsIgnoreCase(target.getAbsolutePath())) {
                target = PrompterProUtils.resolveNameConflict(target);
                boolean renamed = mEditingFile.renameTo(target);
                if (!renamed) {
                    target = mEditingFile;
                }
            } else {
                target = mEditingFile;
            }
        } else {
            target = PrompterProUtils.resolveNameConflict(target);
        }

        boolean ok = PrompterProUtils.writeUtf8Text(target, content);
        if (!ok) {
            ToastUtil.toast(this, getString(R.string.prompter_file_load_err_1));
            return null;
        }
        return target;
    }
}
