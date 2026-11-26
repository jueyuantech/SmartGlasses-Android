package com.jueyuantech.glasses.scene.minutes;

import android.Manifest;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.RemoteViewCoordinator;
import com.jueyuantech.glasses.scene.speech.config.ui.SpeechLanguageConfigFragment;
import com.jueyuantech.glasses.scene.sttcore.SttSceneValues;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.Utils;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public class MinutesActivity extends AppCompatActivity implements View.OnClickListener {
    private static final int PERMISSION_REQUEST_CODE_RECORD = 301;
    private static final int SUMMARY_MAX_LENGTH = 20;

    private ImageView backIv;
    private ImageView settingsIv;
    private TextView titleTv;
    private TextView deleteActionTv;
    private ListView recordLv;
    private TextView emptyTv;
    private Button recordBtn;
    private LinearLayout languageRow;
    private TextView currentLanguageTv;

    private MinutesRepository repository;
    private final List<MinutesRecord> records = new ArrayList<>();
    private final Set<Long> selectedRecordIds = new LinkedHashSet<>();
    private MinutesListAdapter adapter;
    private boolean selectionMode;
    private MinutesSnapshot currentSnapshot = new MinutesSnapshot(MinutesSnapshot.STATE_IDLE, -1L, null);
    private boolean pendingAutoNavigateToDetail;
    @Nullable
    private ProgressDialog startingProgressDialog;

    private final MinutesStore.Listener storeListener = snapshot -> runOnUiThread(() -> {
        MinutesSnapshot previous = currentSnapshot;
        currentSnapshot = snapshot;
        boolean tickOnly = isTickOnlyUpdate(previous, snapshot);
        if (tickOnly) {
            updateActiveRecordingItemDuration();
        } else {
            reloadRecords();
        }
        updateRecordButton();
        refreshLanguageRow();
        if (snapshot.getErrorMessage() != null && !snapshot.getErrorMessage().isEmpty()) {
            ToastUtil.toast(this, snapshot.getErrorMessage());
        }
        handlePendingAutoNavigate(snapshot);
    });

    private static boolean isTickOnlyUpdate(@NonNull MinutesSnapshot previous, @NonNull MinutesSnapshot incoming) {
        return previous.getState() == incoming.getState()
                && previous.getActiveRecordId() == incoming.getActiveRecordId()
                && Objects.equals(previous.getErrorMessage(), incoming.getErrorMessage())
                && previous.getElapsedSeconds() != incoming.getElapsedSeconds();
    }

    private void updateActiveRecordingItemDuration() {
        if (recordLv == null || adapter == null) {
            return;
        }
        long activeId = currentSnapshot.getActiveRecordId();
        if (activeId <= 0L) {
            return;
        }
        int childCount = recordLv.getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = recordLv.getChildAt(i);
            if (child == null) {
                continue;
            }
            Object tag = child.getTag();
            if (!(tag instanceof ViewHolder)) {
                continue;
            }
            int position = recordLv.getPositionForView(child);
            if (position < 0 || position >= records.size()) {
                continue;
            }
            MinutesRecord item = records.get(position);
            if (item == null || item.getId() != activeId) {
                continue;
            }
            ViewHolder holder = (ViewHolder) tag;
            if (holder.durationTv == null) {
                continue;
            }
            boolean activeRecord = !currentSnapshot.isIdle();
            if (activeRecord && currentSnapshot.isRecording()) {
                holder.durationTv.setText(getString(
                        R.string.minutes_status_recording_with_time,
                        formatTickSeconds(currentSnapshot.getElapsedSeconds())
                ));
            } else {
                holder.durationTv.setText(getString(R.string.minutes_status_recording));
            }
            holder.durationTv.setTextColor(ContextCompat.getColor(
                    this,
                    activeRecord ? R.color.venus_green : android.R.color.darker_gray
            ));
            break;
        }
    }

    @NonNull
    private static String formatTickSeconds(int totalSeconds) {
        int safe = Math.max(0, totalSeconds);
        int hours = safe / 3600;
        int minutes = (safe % 3600) / 60;
        int seconds = safe % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_minutes);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        repository = new MinutesRepository(this);

        backIv = findViewById(R.id.iv_back);
        settingsIv = findViewById(R.id.iv_settings);
        titleTv = findViewById(R.id.tv_title);
        deleteActionTv = findViewById(R.id.tv_action_delete);
        recordLv = findViewById(R.id.lv_minutes);
        emptyTv = findViewById(R.id.tv_empty);
        recordBtn = findViewById(R.id.btn_record_toggle);
        languageRow = findViewById(R.id.ll_language_select);
        currentLanguageTv = findViewById(R.id.tv_current_language);

        backIv.setOnClickListener(this);
        settingsIv.setOnClickListener(this);
        deleteActionTv.setOnClickListener(this);
        recordBtn.setOnClickListener(this);
        languageRow.setOnClickListener(this);
        titleTv.setText(R.string.minutes_title);
        refreshLanguageRow();

        adapter = new MinutesListAdapter(this, records);
        recordLv.setAdapter(adapter);
        recordLv.setEmptyView(emptyTv);
        recordLv.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= records.size()) {
                return;
            }
            if (selectionMode) {
                toggleSelection(position);
                return;
            }
            MinutesRecord record = records.get(position);
            if (isBusyRecording() && currentSnapshot.getActiveRecordId() != record.getId()) {
                ToastUtil.toast(this, R.string.minutes_only_active_record_detail);
                return;
            }
            openRecordDetail(record);
        });
        recordLv.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= records.size()) {
                return true;
            }
            if (isBusyRecording()) {
                ToastUtil.toast(this, R.string.minutes_delete_unavailable_while_running);
                return true;
            }
            if (!selectionMode) {
                enterSelectionMode();
            }
            toggleSelection(position);
            return true;
        });

        updateSelectionUi();
        updateRecordButton();
    }

    @Override
    protected void onResume() {
        super.onResume();
        MinutesStore.getInstance().addListener(storeListener);
        reloadRecords();
        refreshLanguageRow();
    }

    @Override
    protected void onPause() {
        MinutesStore.getInstance().removeListener(storeListener);
        dismissStartingProgressDialog();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        dismissStartingProgressDialog();
        super.onDestroy();
    }

    @Override
    public void onClick(View v) {
        if (v == null) {
            return;
        }
        int viewId = v.getId();
        if (viewId == R.id.iv_back) {
            onBackPressed();
        } else if (viewId == R.id.iv_settings) {
            startActivity(new Intent(this, MinutesSettingsActivity.class));
        } else if (viewId == R.id.ll_language_select) {
            if (isBusyRecording()) {
                return;
            }
            showLanguageDialog();
        } else if (viewId == R.id.tv_action_delete) {
            confirmDeleteSelected();
        } else if (viewId == R.id.btn_record_toggle) {
            toggleRecordAction();
        }
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            exitSelectionMode();
            return;
        }
        if (isBusyRecording()) {
            showExitDialog();
            return;
        }
        finish();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != PERMISSION_REQUEST_CODE_RECORD) {
            return;
        }
        boolean granted = true;
        for (int result : grantResults) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                granted = false;
                break;
            }
        }
        if (granted) {
            startRecording();
        }
    }

    private void reloadRecords() {
        records.clear();
        records.addAll(repository.getRecords());
        pruneInvalidSelections();
        adapter.notifyDataSetChanged();
        updateSelectionUi();
    }

    private void toggleRecordAction() {
        if (currentSnapshot.isStarting() || currentSnapshot.isStopping()) {
            return;
        }
        if (currentSnapshot.isRecording()) {
            startService(MinutesService.createStopIntent(this));
            return;
        }
        if (!isRecordPermissionGranted()) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, PERMISSION_REQUEST_CODE_RECORD);
            return;
        }
        startRecording();
    }

    private void startRecording() {
        if (!MinutesSpeechSpecFactory.isSupported()) {
            ToastUtil.toast(this, R.string.minutes_only_h6);
            return;
        }
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(this, R.string.tips_no_device_connected);
            return;
        }
        if (!UserPromptHelper.ensureNetworkAvailable(this, "minutes.startRecording")) {
            return;
        }
        if (selectionMode) {
            exitSelectionMode();
        }
        int blockingViewId = RemoteViewCoordinator.getActiveRemoteViewId();
        if (RemoteViewCoordinator.isBlockingView(blockingViewId, MinutesConstants.REMOTE_VIEW_ID)) {
            showSwitchViewDialog(blockingViewId);
            return;
        }
        markPendingAutoNavigate();
        startSceneEntry();
    }

    private void startSceneEntry() {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            clearPendingAutoNavigate();
            ToastUtil.toast(this, R.string.tips_no_device_connected);
            return;
        }
        if (!UserPromptHelper.ensureNetworkAvailable(this, "minutes.startSceneEntry")) {
            clearPendingAutoNavigate();
            return;
        }
        if (!isRecordPermissionGranted()) {
            clearPendingAutoNavigate();
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, PERMISSION_REQUEST_CODE_RECORD);
            return;
        }
        DeviceManager.getInstance().requestSetView(MinutesConstants.REMOTE_VIEW_ID, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                runOnUiThread(() -> startService(MinutesService.createStartIntent(MinutesActivity.this)));
            }

            @Override
            public void onError(int code, String msg) {
                runOnUiThread(() -> {
                    clearPendingAutoNavigate();
                    UserPromptHelper.showSetViewFailure(MinutesActivity.this, "minutes.setView", code, msg);
                });
            }
        });
    }

    private void clearPendingAutoNavigate() {
        pendingAutoNavigateToDetail = false;
        dismissStartingProgressDialog();
    }

    private void showSwitchViewDialog(int blockingViewId) {
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.stt_switch_scene_title)
                .setMessage(getString(
                        R.string.stt_switch_scene_message,
                        RemoteViewCoordinator.getViewTitle(this, blockingViewId),
                        getString(R.string.minutes_title)
                ))
                .setPositiveButton(R.string.stt_switch_scene_confirm, (dialog, which) -> {
                    markPendingAutoNavigate();
                    RemoteViewCoordinator.stopViewAndGoHome(
                            this,
                            blockingViewId,
                            this::startSceneEntry,
                            (code, msg) -> runOnUiThread(() -> {
                                clearPendingAutoNavigate();
                                UserPromptHelper.showSetViewFailure(
                                        MinutesActivity.this,
                                        "minutes.setView",
                                        code,
                                        msg
                                );
                            })
                    );
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void showExitDialog() {
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.stt_exit_scene_title)
                .setMessage(getString(R.string.stt_exit_scene_message, getString(R.string.minutes_title)))
                .setPositiveButton(R.string.stt_exit_scene_stop_and_exit, (dialog, which) -> {
                    startService(MinutesService.createStopIntent(this));
                    finish();
                })
                .setNegativeButton(R.string.stt_exit_scene_leave_background, (dialog, which) -> {
                    ToastUtil.toast(
                            this,
                            getString(R.string.stt_scene_running_in_background, getString(R.string.minutes_title))
                    );
                    finish();
                })
                .setNeutralButton(R.string.btn_cancel, null)
                .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private boolean isRecordPermissionGranted() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return true;
        }
        return ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isBusyRecording() {
        return currentSnapshot.isStarting() || currentSnapshot.isRecording() || currentSnapshot.isStopping();
    }

    private void enterSelectionMode() {
        selectionMode = true;
        updateSelectionUi();
        adapter.notifyDataSetChanged();
    }

    private void exitSelectionMode() {
        selectionMode = false;
        selectedRecordIds.clear();
        updateSelectionUi();
        adapter.notifyDataSetChanged();
    }

    private void toggleSelection(int position) {
        if (position < 0 || position >= records.size()) {
            return;
        }
        long recordId = records.get(position).getId();
        if (selectedRecordIds.contains(recordId)) {
            selectedRecordIds.remove(recordId);
        } else {
            selectedRecordIds.add(recordId);
        }
        updateSelectionUi();
        adapter.notifyDataSetChanged();
    }

    private void updateSelectionUi() {
        titleTv.setText(selectionMode
                ? getString(R.string.minutes_selection_title, selectedRecordIds.size())
                : getString(R.string.minutes_title));
        deleteActionTv.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
        settingsIv.setVisibility(View.GONE);
        recordBtn.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
        if (languageRow != null) {
            languageRow.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
        }
        boolean canDelete = selectionMode && !selectedRecordIds.isEmpty();
        deleteActionTv.setEnabled(canDelete);
        deleteActionTv.setAlpha(canDelete ? 1f : 0.4f);
    }

    private void refreshLanguageRow() {
        if (languageRow == null || currentLanguageTv == null) {
            return;
        }
        boolean busy = isBusyRecording();
        languageRow.setEnabled(!busy);
        languageRow.setAlpha(busy ? 0.5f : 1f);
        currentLanguageTv.setText(MinutesLanguageStore.getDisplayTitle(this, null));
    }

    private void showLanguageDialog() {
        String currentLangId = MinutesLanguageStore.getSelectedLanguageId(this);
        SpeechLanguageConfigFragment fragment = SpeechLanguageConfigFragment.newInstance(
                SttSceneValues.OWNER_MINUTES, currentLangId);
        fragment.setExternalSelectionListener(languageId -> {
            MinutesLanguageStore.setSelectedLanguageId(languageId);
            refreshLanguageRow();
        });
        fragment.setListener(() -> refreshLanguageRow());
        fragment.show(getSupportFragmentManager(), "minutesLanguageConfig");
    }

    private void updateRecordButton() {
        if (currentSnapshot.isStarting()) {
            recordBtn.setText(R.string.minutes_action_starting);
            recordBtn.setBackgroundResource(R.drawable.bg_home_primary_action);
            recordBtn.setEnabled(false);
            return;
        }
        if (currentSnapshot.isStopping()) {
            recordBtn.setText(R.string.minutes_action_stopping);
            recordBtn.setBackgroundResource(R.drawable.bg_minutes_stop_action);
            recordBtn.setEnabled(false);
            return;
        }
        if (currentSnapshot.isRecording()) {
            recordBtn.setText(R.string.minutes_action_stop);
            recordBtn.setBackgroundResource(R.drawable.bg_minutes_stop_action);
            recordBtn.setEnabled(true);
            return;
        }
        recordBtn.setText(R.string.minutes_action_start);
        recordBtn.setBackgroundResource(R.drawable.bg_home_primary_action);
        recordBtn.setEnabled(true);
    }

    private void pruneInvalidSelections() {
        if (selectedRecordIds.isEmpty()) {
            return;
        }
        Set<Long> existingIds = new LinkedHashSet<>();
        for (MinutesRecord record : records) {
            existingIds.add((long) record.getId());
        }
        Iterator<Long> iterator = selectedRecordIds.iterator();
        while (iterator.hasNext()) {
            if (!existingIds.contains(iterator.next())) {
                iterator.remove();
            }
        }
        if (selectionMode && selectedRecordIds.isEmpty()) {
            selectionMode = false;
        }
    }

    private void confirmDeleteSelected() {
        if (!selectionMode || selectedRecordIds.isEmpty()) {
            return;
        }
        if (isBusyRecording()) {
            ToastUtil.toast(this, R.string.minutes_delete_unavailable_while_running);
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setMessage(getString(R.string.minutes_delete_message, selectedRecordIds.size()))
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_sure, (confirmDialog, which) -> deleteSelected())
                .create();
        dialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, dialog);
    }

    private void deleteSelected() {
        int deletedCount = 0;
        List<MinutesRecord> targets = new ArrayList<>();
        for (MinutesRecord record : records) {
            if (selectedRecordIds.contains((long) record.getId())) {
                targets.add(record);
            }
        }
        for (MinutesRecord record : targets) {
            if (repository.deleteRecord(record)) {
                deletedCount++;
            }
        }
        if (deletedCount <= 0) {
            ToastUtil.toast(this, R.string.minutes_delete_failed);
            return;
        }
        exitSelectionMode();
        reloadRecords();
        ToastUtil.toast(this, getString(R.string.minutes_delete_success, deletedCount));
    }

    private void openRecordDetail(@NonNull MinutesRecord record) {
        Intent intent = new Intent(this, MinutesTranscriptActivity.class);
        intent.putExtra(MinutesTranscriptActivity.EXTRA_RECORD_ID, (long) record.getId());
        startActivity(intent);
    }

    private void showRenameDialog(@NonNull MinutesRecord record) {
        EditText editText = new EditText(this);
        editText.setText(record.getTitle());
        editText.setSelection(editText.getText().length());
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.minutes_rename_title)
                .setView(editText)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_sure, (renameDialog, which) -> {
                    String newTitle = editText.getText() == null ? "" : editText.getText().toString().trim();
                    if (newTitle.isEmpty()) {
                        ToastUtil.toast(this, R.string.minutes_rename_empty);
                        return;
                    }
                    repository.updateTitle(record.getId(), newTitle);
                    reloadRecords();
                })
                .create();
        dialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, dialog);
    }

    @NonNull
    private String summarizeText(@Nullable String text) {
        if (text == null || text.trim().isEmpty()) {
            return "";
        }
        String normalized = text.replace('\n', ' ').trim();
        if (normalized.length() <= SUMMARY_MAX_LENGTH) {
            return normalized;
        }
        return normalized.substring(0, SUMMARY_MAX_LENGTH);
    }

    private void markPendingAutoNavigate() {
        pendingAutoNavigateToDetail = true;
        showStartingProgressDialog();
    }

    private void showStartingProgressDialog() {
        if (isFinishing() || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed())) {
            return;
        }
        if (startingProgressDialog == null) {
            startingProgressDialog = new ProgressDialog(this);
            startingProgressDialog.setProgressStyle(ProgressDialog.STYLE_SPINNER);
            startingProgressDialog.setCancelable(false);
            startingProgressDialog.setCanceledOnTouchOutside(false);
        }
        startingProgressDialog.setMessage(getString(R.string.minutes_action_starting));
        if (!startingProgressDialog.isShowing()) {
            startingProgressDialog.show();
        }
    }

    private void dismissStartingProgressDialog() {
        if (startingProgressDialog != null && startingProgressDialog.isShowing()) {
            try {
                startingProgressDialog.dismiss();
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void handlePendingAutoNavigate(@NonNull MinutesSnapshot snapshot) {
        if (!pendingAutoNavigateToDetail) {
            return;
        }
        if (snapshot.isRecording() && snapshot.getActiveRecordId() > 0L) {
            pendingAutoNavigateToDetail = false;
            dismissStartingProgressDialog();
            MinutesRecord target = repository.getRecordById(snapshot.getActiveRecordId());
            if (target != null) {
                openRecordDetail(target);
            }
            return;
        }
        boolean errorOrIdle = (snapshot.getErrorMessage() != null && !snapshot.getErrorMessage().isEmpty())
                || (snapshot.isIdle() && snapshot.getActiveRecordId() <= 0L);
        if (errorOrIdle) {
            pendingAutoNavigateToDetail = false;
            dismissStartingProgressDialog();
        }
    }

    private final class MinutesListAdapter extends BaseAdapter {
        private final Context context;
        private final List<MinutesRecord> items;

        MinutesListAdapter(@NonNull Context context, @NonNull List<MinutesRecord> items) {
            this.context = context;
            this.items = items;
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(context).inflate(R.layout.item_minutes_record, parent, false);
                holder = new ViewHolder();
                holder.titleTv = convertView.findViewById(R.id.tv_title);
                holder.summaryTv = convertView.findViewById(R.id.tv_summary);
                holder.timeTv = convertView.findViewById(R.id.tv_time);
                holder.durationTv = convertView.findViewById(R.id.tv_duration);
                holder.renameIv = convertView.findViewById(R.id.iv_rename);
                holder.selectedIv = convertView.findViewById(R.id.iv_selected);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }
            MinutesRecord item = items.get(position);
            boolean selected = selectedRecordIds.contains((long) item.getId());
            boolean activeRecord = currentSnapshot.getActiveRecordId() == item.getId() && !currentSnapshot.isIdle();
            convertView.setBackgroundResource(activeRecord
                    ? R.drawable.bg_minutes_item_recording
                    : R.drawable.bg_btn_func_switch);
            holder.titleTv.setText(item.getTitle());
            holder.summaryTv.setText(summarizeText(item.getTranscribeText()));
            holder.summaryTv.setVisibility(holder.summaryTv.getText().length() == 0 ? View.GONE : View.VISIBLE);
            holder.timeTv.setText(Utils.getTimeStr(item.getStartTime()));
            if (activeRecord && currentSnapshot.isRecording()) {
                holder.durationTv.setText(context.getString(
                        R.string.minutes_status_recording_with_time,
                        formatTickSeconds(currentSnapshot.getElapsedSeconds())
                ));
            } else if (activeRecord) {
                holder.durationTv.setText(context.getString(R.string.minutes_status_recording));
            } else {
                holder.durationTv.setText(formatDuration(item.getDuration()));
            }
            holder.durationTv.setTextColor(ContextCompat.getColor(
                    context,
                    activeRecord ? R.color.venus_green : android.R.color.darker_gray
            ));
            holder.renameIv.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
            holder.renameIv.setOnClickListener(v -> showRenameDialog(item));
            holder.selectedIv.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            holder.selectedIv.setImageResource(
                    selected ? R.drawable.baseline_check_circle_24 : R.drawable.baseline_radio_button_unchecked_24
            );
            return convertView;
        }

        @NonNull
        private String formatDuration(long durationMs) {
            long totalSeconds = Math.max(0L, durationMs / 1000L);
            if (totalSeconds >= 3600L) {
                return String.format(Locale.CHINA, "%d小时%02d分", totalSeconds / 3600L, (totalSeconds % 3600L) / 60L);
            }
            if (totalSeconds >= 60L) {
                return String.format(Locale.CHINA, "%d分钟", totalSeconds / 60L);
            }
            return String.format(Locale.CHINA, "%d秒", totalSeconds);
        }
    }

    private static final class ViewHolder {
        TextView titleTv;
        TextView summaryTv;
        TextView timeTv;
        TextView durationTv;
        ImageView renameIv;
        ImageView selectedIv;
    }
}
