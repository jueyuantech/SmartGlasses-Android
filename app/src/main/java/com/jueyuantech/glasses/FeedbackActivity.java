package com.jueyuantech.glasses;

import androidx.appcompat.app.AppCompatActivity;

import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.util.ToastUtil;

public class FeedbackActivity extends AppCompatActivity implements View.OnClickListener {
    private static final int MAX_FEEDBACK_CONTENT_LENGTH = 500;
    private static final int AUTO_TITLE_MAX_LENGTH = 20;

    private ImageView mBackIv;
    private EditText mContentEt;
    private TextView mContentCountTv;
    private Button mCommitBtn;
    private EditText mContactEt;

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
        }
    }

    private void commit() {
        String rawContent = mContentEt.getEditableText() == null ? "" : mContentEt.getEditableText().toString();
        if (TextUtils.isEmpty(rawContent.trim())) {
            ToastUtil.toast(FeedbackActivity.this, getString(R.string.feedback_content_empty));
            return;
        }
        String contact = mContactEt.getEditableText() == null ? "" : mContactEt.getEditableText().toString().trim();
        if (TextUtils.isEmpty(contact)) {
            ToastUtil.toast(FeedbackActivity.this, getString(R.string.feedback_contact_empty));
            return;
        }
        if (!UserPromptHelper.ensureNetworkAvailable(this, "feedback.commit")) {
            return;
        }

        // TODO backend service

    }

    private void updateContentCount(int count) {
        mContentCountTv.setText(getString(R.string.feedback_content_count_format, count, MAX_FEEDBACK_CONTENT_LENGTH));
    }

    private String buildFeedbackTitle(String content) {
        String normalizedContent = content == null ? "" : content.trim().replaceAll("\\s+", " ");
        if (normalizedContent.length() <= AUTO_TITLE_MAX_LENGTH) {
            return normalizedContent;
        }
        return normalizedContent.substring(0, AUTO_TITLE_MAX_LENGTH);
    }
}
