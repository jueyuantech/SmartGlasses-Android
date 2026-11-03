package com.jueyuantech.glasses.permission;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.app.ActivityCompat;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import com.jueyuantech.glasses.NotificationPushManager;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.util.PermissionUtil;

public class PermissionGuideFragment extends BottomSheetDialogFragment implements View.OnClickListener {

    private static final String ARG_PARAM1 = "param1";
    private static final String ARG_PARAM2 = "param2";

    private String mParam1;
    private String mParam2;

    private ImageView mCloseBtn;
    private TextView mNotificationPushBtn;
    private TextView mBatteryUnrestrictedBtn;
    private TextView mNotificationAccessBtn;
    private TextView mLocationBtn;

    public PermissionGuideFragment() {
    }

    public static PermissionGuideFragment newInstance(String param1, String param2) {
        PermissionGuideFragment fragment = new PermissionGuideFragment();
        Bundle args = new Bundle();
        args.putString(ARG_PARAM1, param1);
        args.putString(ARG_PARAM2, param2);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            mParam1 = getArguments().getString(ARG_PARAM1);
            mParam2 = getArguments().getString(ARG_PARAM2);
        }
        setStyle(STYLE_NORMAL, R.style.FuncConfigDialog);
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        View rootView = inflater.inflate(R.layout.fragment_permission_guide, container, false);
        mCloseBtn = rootView.findViewById(R.id.iv_close);
        mCloseBtn.setOnClickListener(this);

        mNotificationPushBtn = rootView.findViewById(R.id.btn_permission_notification_push);
        mBatteryUnrestrictedBtn = rootView.findViewById(R.id.btn_permission_battery_unrestricted);
        mNotificationAccessBtn = rootView.findViewById(R.id.btn_permission_notification_access);
        mLocationBtn = rootView.findViewById(R.id.btn_permission_location);

        mNotificationPushBtn.setOnClickListener(this);
        mBatteryUnrestrictedBtn.setOnClickListener(this);
        mNotificationAccessBtn.setOnClickListener(this);
        mLocationBtn.setOnClickListener(this);

        return rootView;
    }

    @Override
    public void onResume() {
        super.onResume();
        updateView();
        if (isAdded() && areAllRequiredPermissionsGranted(requireContext())) {
            dismiss();
        }
    }

    public static boolean areAllRequiredPermissionsGranted(Context context) {
        boolean notificationEnabled = PermissionUtil.isNotificationEnabled(context);
        boolean batteryUnrestricted = PermissionUtil.isBatteryUnrestricted(context);
        boolean notificationListenerEnabled = NotificationPushManager.getInstance().isNotificationListenerEnabled();
        boolean mapPermissionGranted;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            mapPermissionGranted = ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    || ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
        } else {
            mapPermissionGranted = true;
        }
        return notificationEnabled
                && batteryUnrestricted
                // && notificationListenerEnabled
                && mapPermissionGranted;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_close:
                dismiss();
                break;
            case R.id.btn_permission_notification_push:
                if (isAdded() && getActivity() != null) {
                    PermissionUtil.openPush(requireActivity());
                }
                break;
            case R.id.btn_permission_battery_unrestricted:
                if (isAdded() && getActivity() != null) {
                    PermissionUtil.ignoreBatteryOptimization(requireActivity());
                }
                break;
            case R.id.btn_permission_notification_access:
                if (isAdded() && getActivity() != null) {
                    Intent intent = new Intent(requireActivity(), PermissionIntroActivity.class);
                    intent.putExtra(PermissionIntroActivity.EXTRA_PERMISSION_TYPE, PermissionIntroActivity.TYPE_NOTIFICATION_ACCESS);
                    startActivity(intent);
                }
                break;
            case R.id.btn_permission_location:
                if (isAdded() && getActivity() != null) {
                    Intent intent = new Intent(requireActivity(), PermissionIntroActivity.class);
                    intent.putExtra(PermissionIntroActivity.EXTRA_PERMISSION_TYPE, PermissionIntroActivity.TYPE_LOCATION);
                    startActivity(intent);
                }
                break;
            default:
        }
    }

    private void updateView() {
        refreshPermissionButton(mNotificationPushBtn, PermissionUtil.isNotificationEnabled(requireContext()));

        refreshPermissionButton(mBatteryUnrestrictedBtn, PermissionUtil.isBatteryUnrestricted(requireContext()));

        refreshPermissionButton(mNotificationAccessBtn, isNotificationListenerEnabled());

        refreshPermissionButton(mLocationBtn, isMapPermissionGranted());
    }

    private boolean isNotificationListenerEnabled() {
        return NotificationPushManager.getInstance().isNotificationListenerEnabled();
    }

    private boolean isMapPermissionGranted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ActivityCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    || ActivityCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
        } else {
            return true;
        }
    }

    private void refreshPermissionButton(TextView button, boolean granted) {
        if (granted) {
            button.setText(R.string.permission_guide_btn_granted);
            button.setTextColor(getResources().getColor(R.color.text_secondary));
            button.setBackgroundResource(R.drawable.bg_model_unselected);
            button.setEnabled(false);
        } else {
            button.setText(R.string.permission_guide_btn_enable);
            button.setTextColor(getResources().getColor(R.color.white));
            button.setBackgroundResource(R.drawable.bg_home_primary_action);
            button.setEnabled(true);
        }
    }
}
