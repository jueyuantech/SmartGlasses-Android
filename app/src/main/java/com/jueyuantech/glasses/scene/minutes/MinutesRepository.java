package com.jueyuantech.glasses.scene.minutes;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.db.DBHelper;

import java.io.File;
import java.util.List;

public final class MinutesRepository {
    // 统一收口 minutes 的表读写，避免 Activity/Service 直接碰 DBHelper。
    private final DBHelper dbHelper;

    public MinutesRepository(@NonNull Context context) {
        dbHelper = new DBHelper(context.getApplicationContext());
    }

    public long createRecord(@NonNull MinutesRecord record) {
        return dbHelper.createMinutesRecord(record);
    }

    @NonNull
    public List<MinutesRecord> getRecords() {
        return dbHelper.getMinutesRecords();
    }

    @Nullable
    public MinutesRecord getRecordById(long recordId) {
        return dbHelper.getMinutesRecordById(recordId);
    }

    public void markCompleted(long recordId, long startTime, long endTime, int state) {
        dbHelper.completeMinutesRecord(recordId, startTime, endTime, state);
    }

    public void updateTitle(long recordId, @NonNull String title) {
        dbHelper.updateMinutesTitle(recordId, title);
    }

    public void updateTranscribe(long recordId, int transcribeStatus, @Nullable String transcribeText) {
        dbHelper.updateMinutesTranscribe(recordId, transcribeStatus, transcribeText);
    }

    public long createTranscriptItem(@NonNull MinutesTranscriptItem item) {
        return dbHelper.createMinutesTranscriptItem(item);
    }

    public void updateTranscriptItem(long itemId, @NonNull String text, boolean isFinal) {
        dbHelper.updateMinutesTranscriptItem(itemId, text, isFinal);
    }

    @NonNull
    public List<MinutesTranscriptItem> getTranscriptItems(long recordId) {
        return dbHelper.getMinutesTranscriptItems(recordId);
    }

    // 第一版先把“转录/总结”标成待实现，占住数据位。
    public void markTodoTexts(long recordId) {
        dbHelper.updateMinutesTexts(
                recordId,
                MinutesRecord.RESULT_STATUS_TODO,
                null,
                MinutesRecord.RESULT_STATUS_TODO,
                null
        );
    }

    public boolean deleteRecord(@NonNull MinutesRecord record) {
        deleteAudioAndDerivedFiles(record.getAudioFilePath());
        return dbHelper.deleteMinutesRecord(record.getId()) > 0;
    }

    private void deleteAudioAndDerivedFiles(@Nullable String audioFilePath) {
        if (audioFilePath == null || audioFilePath.isEmpty()) {
            return;
        }
        File pcmFile = new File(audioFilePath);
        if (pcmFile.exists()) {
            pcmFile.delete();
        }
        String pcmPath = pcmFile.getAbsolutePath();
        if (pcmPath.endsWith(".pcm")) {
            String basePath = pcmPath.substring(0, pcmPath.length() - 4);
            deleteIfExists(basePath + ".wav");
            deleteIfExists(basePath + ".txt");
        }
    }

    private void deleteIfExists(@NonNull String filePath) {
        File file = new File(filePath);
        if (file.exists()) {
            file.delete();
        }
    }
}
