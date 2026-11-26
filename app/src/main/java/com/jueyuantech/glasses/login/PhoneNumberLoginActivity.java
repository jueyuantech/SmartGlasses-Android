package com.jueyuantech.glasses.login;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.Selection;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.gson.Gson;
import com.jueyuantech.glasses.PolicyActivity;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.TermsActivity;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.net.bean.CountryResult;
import com.jueyuantech.glasses.util.ToastUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class PhoneNumberLoginActivity extends AppCompatActivity implements View.OnClickListener {

    private final Gson gson = new Gson();

    private ImageView mBackIv;
    private View mCountryCodeContainer;
    private TextView mCountryCodeTv;
    private EditText mPhoneNumberEt;
    private ImageView mAgreementCb;
    private TextView mAgreementTv;
    private Button mSendCodeBtn;

    private final List<CountryResult.CountryBean> mCountryList = new ArrayList<>();
    private CountryResult.CountryBean mCurrentCountry;

    private boolean accept = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_phone_number_login);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);
        mAgreementCb = findViewById(R.id.cb_agreement);
        mAgreementCb.setOnClickListener(this);
        mAgreementTv = findViewById(R.id.tv_agreement);
        initAgreementTipLink(mAgreementTv);

        mSendCodeBtn = findViewById(R.id.btn_send_code);
        mSendCodeBtn.setOnClickListener(this);
        mSendCodeBtn.setEnabled(false);

        mCountryCodeContainer = findViewById(R.id.ll_country_code);
        mCountryCodeContainer.setOnClickListener(this);
        mCountryCodeTv = findViewById(R.id.tv_country_code);

        mPhoneNumberEt = findViewById(R.id.et_phone_number);
        mPhoneNumberEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {

            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                mSendCodeBtn.setEnabled(isPhoneNumberValid());
            }

            @Override
            public void afterTextChanged(Editable s) {

            }
        });

        fetchCountries();
    }

    /**
     * 拉取国际电话区号列表。
     * 失败时默认一个中国大陆条目，避免页面不可用。
     */
    private void fetchCountries() {
        // TODO backend service

        applyFallbackCountry();

    }

    private void applyFallbackCountry() {
        if (mCountryList.isEmpty()) {
            CountryResult.CountryBean fallback = new CountryResult.CountryBean();
            fallback.setDialCode("86");
            fallback.setDialPrefix("+86");
            fallback.setCountryNameZh("中国内地");
            fallback.setCountryNameEn("Chinese Mainland");
            fallback.setSort(1);
            mCountryList.add(fallback);
        }
        mCurrentCountry = mCountryList.get(0);
        refreshCountryCodeView();
        mSendCodeBtn.setEnabled(isPhoneNumberValid());
    }

    private void refreshCountryCodeView() {
        if (mCurrentCountry != null) {
            mCountryCodeTv.setText(mCurrentCountry.getDialPrefix());
        }
    }

    private void showCountryCodeDialog() {
        if (mCountryList.isEmpty()) {
            ToastUtil.toast(this, "国家/地区列表加载中，请稍后再试");
            return;
        }
        final String[] items = new String[mCountryList.size()];
        int checkedIndex = 0;
        for (int i = 0; i < mCountryList.size(); i++) {
            CountryResult.CountryBean item = mCountryList.get(i);
            items[i] = getDisplayName(item) + "  " + item.getDialPrefix();
            if (mCurrentCountry != null
                    && item.getDialCode() != null
                    && item.getDialCode().equals(mCurrentCountry.getDialCode())) {
                checkedIndex = i;
            }
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.phone_number_login_country_code_dialog_title)
                .setSingleChoiceItems(items, checkedIndex, (dialog1, which) -> {
                    mCurrentCountry = mCountryList.get(which);
                    refreshCountryCodeView();
                    mSendCodeBtn.setEnabled(isPhoneNumberValid());
                    dialog1.dismiss();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        dialog.show();

        Window window = dialog.getWindow();
        if (null != window) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 9;
            lp.gravity = Gravity.CENTER;
            window.setAttributes(lp);
        }
    }

    private String getDisplayName(CountryResult.CountryBean item) {
        boolean zh = Locale.getDefault().getLanguage().startsWith("zh");
        return zh ? item.getCountryNameZh() : item.getCountryNameEn();
    }

    @Override
    protected void onResume() {
        super.onResume();

        setAccept(accept);
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                onBackPressed();
                break;
            case R.id.cb_agreement:
                setAccept(!accept);
                break;
            case R.id.ll_country_code:
                showCountryCodeDialog();
                break;
            case R.id.btn_send_code:
                sendCode();
                break;
        }
    }

    private void setAccept(boolean accept) {
        this.accept = accept;
        if (accept) {
            mAgreementCb.setImageResource(R.drawable.baseline_check_circle_24);
        } else {
            mAgreementCb.setImageResource(R.drawable.baseline_radio_button_unchecked_24);
        }
    }

    private void sendCode() {
        if (!accept) {
            showAgreementDialog();
            return;
        }

        toVerifyAct();
        finish();
    }

    /**
     * 服务端按 dialCode 从 5~15 位长度校验，App只做基本长度/纯数字校验。
     */
    private boolean isPhoneNumberValid() {
        String phoneNumber = mPhoneNumberEt.getEditableText().toString();
        if (TextUtils.isEmpty(phoneNumber)) {
            return false;
        }
        if (mCurrentCountry == null) {
            return false;
        }
        // 纯数字
        if (!phoneNumber.matches("^\\d+$")) {
            return false;
        }
        // 长度 5~15
        return phoneNumber.length() >= 5 && phoneNumber.length() <= 15;
    }

    private void initAgreementTipLink(TextView textView) {
        String text = textView.getText().toString();
        final SpannableString textWithLink = new SpannableString(text);

        int termsStartIdx = text.indexOf("《");
        int termsEndIdx = text.indexOf("》");
        int policyStartIdx = text.indexOf("《", termsStartIdx + 1);
        int policyEndIdx = text.indexOf("》", termsEndIdx + 1);

        if (termsStartIdx == -1 || termsEndIdx == -1 || policyStartIdx == -1 || policyEndIdx == -1) {
            return;
        }

        ClickableSpan termsSpan = new ClickableSpan() {
            @Override
            public void onClick(@NonNull View widget) {
                showTerms();
            }

            @Override
            public void updateDrawState(TextPaint ds) {
                super.updateDrawState(ds);
                ds.setColor(ContextCompat.getColor(PhoneNumberLoginActivity.this, R.color.blue_button_bg));
                ds.setUnderlineText(true);
            }
        };

        ClickableSpan policySpan = new ClickableSpan() {
            @Override
            public void onClick(@NonNull View widget) {
                showPolicy();
            }

            @Override
            public void updateDrawState(TextPaint ds) {
                super.updateDrawState(ds);
                ds.setColor(ContextCompat.getColor(PhoneNumberLoginActivity.this, R.color.blue_button_bg));
                ds.setUnderlineText(true);
            }
        };

        textWithLink.setSpan(termsSpan, termsStartIdx, termsEndIdx + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        textWithLink.setSpan(policySpan, policyStartIdx, policyEndIdx + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        textView.setText(textWithLink);
        textView.setMovementMethod(new LinkMovementMethod() {
            @Override
            public boolean onTouchEvent(TextView widget, Spannable buffer, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_UP) {
                    Selection.removeSelection(buffer);
                }
                return super.onTouchEvent(widget, buffer, event);
            }
        });
    }

    private void showAgreementDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.login_agreement_dialog_title);
        builder.setMessage(R.string.login_agreement_dialog_content);
        builder.setPositiveButton(R.string.btn_sure, null);
        AlertDialog dialog = builder.create();
        dialog.show();

        Window window = dialog.getWindow();
        if (null != window) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 9;
            lp.gravity = Gravity.CENTER;
            window.setAttributes(lp);
        }
    }

    private void showTerms() {
        if (!UserPromptHelper.ensureNetworkAvailable(this, "login.terms")) {
            return;
        }
        Intent termsIntent = new Intent(this, TermsActivity.class);
        startActivity(termsIntent);
    }

    private void showPolicy() {
        if (!UserPromptHelper.ensureNetworkAvailable(this, "login.policy")) {
            return;
        }
        Intent policyIntent = new Intent(this, PolicyActivity.class);
        startActivity(policyIntent);
    }

    private void toVerifyAct() {
        // dialPrefix 带 "+" 用于界面展示（如 +86），VerifyActivity 会自行剥成纯数字上送
        String dialPrefix = mCurrentCountry.getDialPrefix();
        String number = mPhoneNumberEt.getEditableText().toString();
        Intent verifyIntent = new Intent(this, PhoneNumberVerifyActivity.class);
        verifyIntent.putExtra("country_code", dialPrefix);
        verifyIntent.putExtra("phone_number", number);
        startActivity(verifyIntent);
    }
}
