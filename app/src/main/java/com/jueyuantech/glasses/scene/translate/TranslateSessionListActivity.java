package com.jueyuantech.glasses.scene.translate;

import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSLATE;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.bean.SpeechSession;
import com.jueyuantech.glasses.common.TestModeGate;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.db.DBHelper;
import com.jueyuantech.glasses.scene.sttcore.SttSceneController;
import com.jueyuantech.glasses.scene.sttcore.SttSceneValues;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.Utils;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class TranslateSessionListActivity extends AppCompatActivity implements View.OnClickListener {
    private ImageView backIv;
    private TextView titleTv;
    private TextView deleteActionTv;
    private ListView sessionLv;
    private TextView emptyTv;

    private DBHelper dbHelper;
    private final List<SpeechSession> speechSessions = new ArrayList<>();
    private final Set<Long> selectedSessionIds = new LinkedHashSet<>();
    private SessionListAdapter sessionListAdapter;
    private boolean selectionMode;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_translate_session_list);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        dbHelper = new DBHelper(this);

        backIv = findViewById(R.id.iv_back);
        backIv.setOnClickListener(this);
        titleTv = findViewById(R.id.tv_title);
        deleteActionTv = findViewById(R.id.tv_action_delete);
        deleteActionTv.setOnClickListener(this);
        sessionLv = findViewById(R.id.lv_session);
        emptyTv = findViewById(R.id.tv_empty);

        sessionListAdapter = new SessionListAdapter(this, speechSessions);
        sessionLv.setAdapter(sessionListAdapter);
        sessionLv.setEmptyView(emptyTv);
        sessionLv.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= speechSessions.size()) {
                return;
            }
            if (selectionMode) {
                toggleSessionSelection(position);
                return;
            }
            SpeechSession speechSession = speechSessions.get(position);
            Intent intent = new Intent(TranslateSessionListActivity.this, TranslateSessionDetailActivity.class);
            intent.putExtra("speech_session", speechSession);
            startActivity(intent);
        });
        sessionLv.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= speechSessions.size()) {
                return true;
            }
            if (SttSceneController.isEntered()) {
                ToastUtil.toast(this, R.string.translate_session_delete_unavailable_while_running);
                return true;
            }
            if (!selectionMode) {
                enterSelectionMode();
            }
            toggleSessionSelection(position);
            return true;
        });
        updateSelectionUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadSessions();
    }

    @Override
    public void onClick(View v) {
        if (v == null) {
            return;
        }
        int viewId = v.getId();
        if (viewId == R.id.iv_back) {
            onBackPressed();
        } else if (viewId == R.id.tv_action_delete) {
            confirmDeleteSelectedSessions();
        }
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            exitSelectionMode();
            return;
        }
        super.onBackPressed();
    }

    private void reloadSessions() {
        speechSessions.clear();
        speechSessions.addAll(dbHelper.getSessionsByFuncTypes(STT_FUNC_TRANSLATE));
        pruneInvalidSelections();
        sessionListAdapter.notifyDataSetChanged();
        updateSelectionUi();
    }

    private void enterSelectionMode() {
        selectionMode = true;
        updateSelectionUi();
        sessionListAdapter.notifyDataSetChanged();
    }

    private void exitSelectionMode() {
        selectionMode = false;
        selectedSessionIds.clear();
        updateSelectionUi();
        sessionListAdapter.notifyDataSetChanged();
    }

    private void toggleSessionSelection(int position) {
        if (position < 0 || position >= speechSessions.size()) {
            return;
        }
        long sessionId = speechSessions.get(position).getId();
        if (selectedSessionIds.contains(sessionId)) {
            selectedSessionIds.remove(sessionId);
        } else {
            selectedSessionIds.add(sessionId);
        }
        updateSelectionUi();
        sessionListAdapter.notifyDataSetChanged();
    }

    private void updateSelectionUi() {
        if (titleTv != null) {
            if (selectionMode) {
                titleTv.setText(getString(R.string.translate_session_selection_title, selectedSessionIds.size()));
            } else {
                titleTv.setText(R.string.title_translate_session_list);
            }
        }
        if (deleteActionTv != null) {
            deleteActionTv.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            boolean canDelete = selectionMode && !selectedSessionIds.isEmpty();
            deleteActionTv.setEnabled(canDelete);
            deleteActionTv.setAlpha(canDelete ? 1f : 0.4f);
        }
    }

    private void pruneInvalidSelections() {
        if (selectedSessionIds.isEmpty()) {
            return;
        }
        Set<Long> existingIds = new LinkedHashSet<>();
        for (SpeechSession session : speechSessions) {
            existingIds.add((long) session.getId());
        }
        Iterator<Long> iterator = selectedSessionIds.iterator();
        while (iterator.hasNext()) {
            if (!existingIds.contains(iterator.next())) {
                iterator.remove();
            }
        }
        if (selectionMode && selectedSessionIds.isEmpty()) {
            selectionMode = false;
        }
    }

    private void confirmDeleteSelectedSessions() {
        if (!selectionMode || selectedSessionIds.isEmpty()) {
            return;
        }
        if (SttSceneController.isEntered()) {
            ToastUtil.toast(this, R.string.translate_session_delete_unavailable_while_running);
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setMessage(getString(R.string.translate_session_delete_message, selectedSessionIds.size()))
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_sure, (confirmDialog, which) -> deleteSelectedSessions())
                .create();
        dialog.show();
        if (dialog.getWindow() != null) {
            WindowManager.LayoutParams lp = dialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8;
            lp.gravity = Gravity.CENTER;
            dialog.getWindow().setAttributes(lp);
        }
    }

    private void deleteSelectedSessions() {
        List<SpeechSession> targetSessions = new ArrayList<>();
        for (SpeechSession session : speechSessions) {
            if (selectedSessionIds.contains((long) session.getId())) {
                targetSessions.add(session);
            }
        }
        int deletedCount = 0;
        for (SpeechSession session : targetSessions) {
            if (!deleteSessionFiles(session)) {
                continue;
            }
            if (dbHelper.deleteSession(session.getId()) > 0) {
                deletedCount++;
            }
        }
        if (deletedCount <= 0) {
            ToastUtil.toast(this, R.string.translate_session_delete_failed);
            return;
        }
        exitSelectionMode();
        reloadSessions();
        ToastUtil.toast(this, getString(R.string.translate_session_delete_success, deletedCount));
    }

    private boolean deleteSessionFiles(@NonNull SpeechSession session) {
        String audioFilePath = session.getAudioFilePath();
        if (audioFilePath != null && !audioFilePath.isEmpty()
                && !deleteFileOrDirectory(new File(audioFilePath))) {
            return false;
        }

        String audioFileName = session.getAudioFileName();
        if (audioFileName != null && !audioFileName.isEmpty() && !audioFileName.contains(" +")) {
            File legacyDir = getExternalFilesDir("VenusPCM");
            if (legacyDir != null
                    && !deleteFileOrDirectory(new File(legacyDir, audioFileName))) {
                return false;
            }
        }
        return true;
    }

    private boolean deleteFileOrDirectory(@NonNull File target) {
        if (!target.exists()) {
            return true;
        }
        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (child != null && !deleteFileOrDirectory(child)) {
                        return false;
                    }
                }
            }
        }
        return target.delete();
    }

    private void showRenameDialog(@NonNull SpeechSession session) {
        EditText editText = new EditText(this);
        editText.setText(session.getTitle());
        editText.setSelection(editText.getText().length());
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.session_rename_title)
                .setView(editText)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_sure, (renameDialog, which) -> {
                    String newTitle = editText.getText() == null ? "" : editText.getText().toString().trim();
                    if (newTitle.isEmpty()) {
                        ToastUtil.toast(this, R.string.session_rename_empty);
                        return;
                    }
                    dbHelper.updateSessionTitle(session.getId(), newTitle);
                    reloadSessions();
                })
                .create();
        dialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, dialog);
    }

    private final class SessionListAdapter extends BaseAdapter {
        private final Context context;
        private final List<SpeechSession> items;

        SessionListAdapter(@NonNull Context context, @NonNull List<SpeechSession> items) {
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
                convertView = LayoutInflater.from(context).inflate(R.layout.item_session, parent, false);
                holder = new ViewHolder();
                holder.titleTv = convertView.findViewById(R.id.tv_title);
                holder.summaryTv = convertView.findViewById(R.id.tv_summary);
                holder.sessionMetaTv = convertView.findViewById(R.id.tv_session_meta);
                holder.timeTv = convertView.findViewById(R.id.tv_time);
                holder.renameIv = convertView.findViewById(R.id.iv_rename);
                holder.selectedIv = convertView.findViewById(R.id.iv_selected);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            SpeechSession item = items.get(position);
            boolean selected = selectedSessionIds.contains((long) item.getId());
            holder.titleTv.setText(item.getTitle());
            holder.summaryTv.setText(item.getSummaryText());
            holder.summaryTv.setVisibility(
                    item.getSummaryText() == null || item.getSummaryText().trim().isEmpty()
                            ? View.GONE
                            : View.VISIBLE
            );
            holder.sessionMetaTv.setVisibility(View.VISIBLE);
            holder.sessionMetaTv.setText(buildSessionMeta(item));
            holder.timeTv.setVisibility(View.GONE);
            holder.renameIv.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
            holder.renameIv.setOnClickListener(v -> showRenameDialog(item));
            holder.selectedIv.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            holder.selectedIv.setImageResource(
                    selected ? R.drawable.baseline_check_circle_24 : R.drawable.baseline_radio_button_unchecked_24
            );
            return convertView;
        }

        @NonNull
        private String buildSessionMeta(@NonNull SpeechSession session) {
            String timeStr = Utils.getTimeStr(session.getCreateDate());
            String bizMode = resolveBizModeTitle(session);
            if (TestModeGate.isEnabled()) {
                return context.getString(
                        R.string.meta_format_translate_testmode,
                        timeStr,
                        bizMode,
                        resolveAudioSourceTitle(session.getAudioSource())
                );
            }
            return context.getString(
                    R.string.meta_format_translate_normal,
                    timeStr,
                    bizMode
            );
        }

        @NonNull
        private String resolveBizModeTitle(@NonNull SpeechSession session) {
            String bizMode = session.getBizMode();
            if (SttSceneValues.MODE_DUAL.equalsIgnoreCase(bizMode)
                    || SttSceneValues.LEGACY_MODE_MUTUAL.equalsIgnoreCase(bizMode)) {
                return context.getString(R.string.func_mutual);
            }
            if (SttSceneValues.MODE_SINGLE.equalsIgnoreCase(bizMode)
                    || SttSceneValues.LEGACY_MODE_TRANSLATE.equalsIgnoreCase(bizMode)
                    || STT_FUNC_TRANSLATE.equals(session.getFuncType())) {
                return context.getString(R.string.func_trans);
            }
            return context.getString(R.string.func_stt);
        }

        @NonNull
        private String resolveAudioSourceTitle(String audioSource) {
            if (SttSceneValues.AUDIO_SOURCE_PHONE.equalsIgnoreCase(audioSource)) {
                return context.getString(R.string.translate_session_audio_source_phone);
            }
            if (SttSceneValues.AUDIO_SOURCE_TWIN.equalsIgnoreCase(audioSource)) {
                return context.getString(R.string.translate_session_audio_source_twin);
            }
            return context.getString(R.string.translate_session_audio_source_glasses);
        }

    }

    private static final class ViewHolder {
        TextView titleTv;
        TextView summaryTv;
        TextView sessionMetaTv;
        TextView timeTv;
        ImageView renameIv;
        ImageView selectedIv;
    }
}
