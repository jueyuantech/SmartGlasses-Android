package com.jueyuantech.glasses.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.jueyuantech.glasses.bean.SpeechMessage;
import com.jueyuantech.glasses.bean.SpeechSession;
import com.jueyuantech.glasses.scene.minutes.MinutesRecord;
import com.jueyuantech.glasses.scene.minutes.MinutesTranscriptItem;
import com.jueyuantech.glasses.util.LogUtil;

import java.util.ArrayList;
import java.util.List;

public class DBHelper extends SQLiteOpenHelper {

    public static final int DATABASE_VERSION = 6;
    public static final String DATABASE_NAME = "glasses.db";

    public DBHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(Constant.SessionEntry.SQL_CREATE_TABLE);
        db.execSQL(Constant.MessageEntry.SQL_CREATE_TABLE);
        db.execSQL(Constant.MinutesEntry.SQL_CREATE_TABLE);
        db.execSQL(Constant.MinutesTranscriptEntry.SQL_CREATE_TABLE);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            addColumnIfMissing(
                    db,
                    Constant.SessionEntry.TABLE_NAME,
                    Constant.SessionEntry.COLUMN_NAME_SCENE_MODE,
                    "TEXT"
            );
        }
        if (oldVersion < 3) {
            addColumnIfMissing(
                    db,
                    Constant.SessionEntry.TABLE_NAME,
                    Constant.SessionEntry.COLUMN_NAME_BIZ_MODE,
                    "TEXT"
            );
        }
        if (oldVersion < 4) {
            createTableIfMissing(db, Constant.MinutesEntry.TABLE_NAME, Constant.MinutesEntry.SQL_CREATE_TABLE);
        }
        if (oldVersion < 5) {
            createTableIfMissing(
                    db,
                    Constant.MinutesTranscriptEntry.TABLE_NAME,
                    Constant.MinutesTranscriptEntry.SQL_CREATE_TABLE
            );
        }
        if (oldVersion < 6) {
            addColumnIfMissing(
                    db,
                    Constant.SessionEntry.TABLE_NAME,
                    Constant.SessionEntry.COLUMN_NAME_SUMMARY_TEXT,
                    "TEXT"
            );
        }
    }

    @Override
    public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {

    }

    public long createSession(SpeechSession speechSession) {
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();

        ContentValues values = new ContentValues();
        values.put(Constant.SessionEntry.COLUMN_NAME_UUID, speechSession.getUuid());
        values.put(Constant.SessionEntry.COLUMN_NAME_TITLE, speechSession.getTitle());
        values.put(Constant.SessionEntry.COLUMN_NAME_FUNC_TYPE, speechSession.getFuncType());
        values.put(Constant.SessionEntry.COLUMN_NAME_BIZ_MODE, speechSession.getBizMode());
        values.put(Constant.SessionEntry.COLUMN_NAME_AUDIO_SOURCE, speechSession.getAudioSource());
        values.put(Constant.SessionEntry.COLUMN_NAME_SCENE_MODE, speechSession.getSceneMode());
        values.put(Constant.SessionEntry.COLUMN_NAME_SUMMARY_TEXT, speechSession.getSummaryText());
        values.put(Constant.SessionEntry.COLUMN_NAME_START_TIME, speechSession.getStartTime());
        values.put(Constant.SessionEntry.COLUMN_NAME_END_TIME, speechSession.getEndTime());
        values.put(Constant.SessionEntry.COLUMN_NAME_DURATION, speechSession.getDuration());
        values.put(Constant.SessionEntry.COLUMN_NAME_AUDIO_FILE_PATH, speechSession.getAudioFilePath());
        values.put(Constant.SessionEntry.COLUMN_NAME_AUDIO_FILE_NAME, speechSession.getAudioFileName());
        values.put(Constant.SessionEntry.COLUMN_NAME_STATE, speechSession.getState());
        values.put(Constant.SessionEntry.COLUMN_NAME_DELETE, speechSession.getDelete());
        values.put(Constant.SessionEntry.COLUMN_NAME_CREATE_TIME, speechSession.getCreateDate() > 0 ? speechSession.getCreateDate() : now);
        values.put(Constant.SessionEntry.COLUMN_NAME_UPDATE_TIME, speechSession.getUpdateDate() > 0 ? speechSession.getUpdateDate() : now);

        return db.insert(Constant.SessionEntry.TABLE_NAME, null, values);
    }

    public List<SpeechSession> getSessions() {
        SQLiteDatabase db = getReadableDatabase();

        List<SpeechSession> speechSessions = new ArrayList<>();
        Cursor cursor = null;
        try {
            cursor = db.query(
                    Constant.SessionEntry.TABLE_NAME,   // The table to query
                    null,             // The array of columns to return (pass null to get all)
                    null,              // The columns for the WHERE clause
                    null,          // The values for the WHERE clause
                    null,                   // don't group the rows
                    null,                   // don't filter by row groups
                    Constant.SessionEntry.COLUMN_NAME_CREATE_TIME + " DESC"               // The sort order
            );

            while (cursor != null && cursor.getCount() > 0 && cursor.moveToNext()) {
                int id = cursor.getInt(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_ID));
                String uuid = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_UUID));
                String userId = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_USER_ID));
                String title = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_TITLE));
                String funcType = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_FUNC_TYPE));
                String bizMode = getOptionalString(cursor, Constant.SessionEntry.COLUMN_NAME_BIZ_MODE);
                long startTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_START_TIME));
                long endTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_END_TIME));
                long duration = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_DURATION));
                String latitude = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_LATITUDE));
                String longitude = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_LONGITUDE));
                String audio_source = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_AUDIO_SOURCE));
                String sceneMode = getOptionalString(cursor, Constant.SessionEntry.COLUMN_NAME_SCENE_MODE);
                String summaryText = getOptionalString(cursor, Constant.SessionEntry.COLUMN_NAME_SUMMARY_TEXT);
                String audio_file_path = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_AUDIO_FILE_PATH));
                String audio_file_name = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_AUDIO_FILE_NAME));
                int state = cursor.getInt(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_STATE));
                int delete = cursor.getInt(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_DELETE));
                long createTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_CREATE_TIME));
                long updateTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_UPDATE_TIME));

                SpeechSession speechSession = new SpeechSession();
                speechSession.setId(id);
                speechSession.setUuid(uuid);
                speechSession.setUserId(userId);
                speechSession.setTitle(title);
                speechSession.setFuncType(funcType);
                speechSession.setBizMode(bizMode);
                speechSession.setStartTime(startTime);
                speechSession.setEndTime(endTime);
                speechSession.setDuration(duration);
                speechSession.setLatitude(latitude);
                speechSession.setLongitude(longitude);
                speechSession.setAudioSource(audio_source);
                speechSession.setSceneMode(sceneMode);
                speechSession.setSummaryText(summaryText);
                speechSession.setAudioFilePath(audio_file_path);
                speechSession.setAudioFileName(audio_file_name);
                speechSession.setState(state);
                speechSession.setDelete(delete);
                speechSession.setCreateDate(createTime);
                speechSession.setUpdateDate(updateTime);

                speechSessions.add(speechSession);
            }
        } finally {
            if (null != cursor) {
                cursor.close();
                cursor = null;
            }
        }

        return speechSessions;
    }

    public List<SpeechSession> getSessionsByFuncTypes(String... funcTypes) {
        if (funcTypes == null || funcTypes.length == 0) {
            return getSessions();
        }
        SQLiteDatabase db = getReadableDatabase();
        List<SpeechSession> speechSessions = new ArrayList<>();
        Cursor cursor = null;
        try {
            StringBuilder selection = new StringBuilder();
            selection.append(Constant.SessionEntry.COLUMN_NAME_FUNC_TYPE).append(" IN (");
            String[] selectionArgs = new String[funcTypes.length];
            for (int i = 0; i < funcTypes.length; i++) {
                if (i > 0) {
                    selection.append(',');
                }
                selection.append('?');
                selectionArgs[i] = funcTypes[i];
            }
            selection.append(')');
            cursor = db.query(
                    Constant.SessionEntry.TABLE_NAME,
                    null,
                    selection.toString(),
                    selectionArgs,
                    null,
                    null,
                    Constant.SessionEntry.COLUMN_NAME_CREATE_TIME + " DESC"
            );

            while (cursor != null && cursor.getCount() > 0 && cursor.moveToNext()) {
                int id = cursor.getInt(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_ID));
                String uuid = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_UUID));
                String userId = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_USER_ID));
                String title = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_TITLE));
                String funcType = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_FUNC_TYPE));
                String bizMode = getOptionalString(cursor, Constant.SessionEntry.COLUMN_NAME_BIZ_MODE);
                long startTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_START_TIME));
                long endTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_END_TIME));
                long duration = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_DURATION));
                String latitude = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_LATITUDE));
                String longitude = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_LONGITUDE));
                String audioSource = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_AUDIO_SOURCE));
                String sceneMode = getOptionalString(cursor, Constant.SessionEntry.COLUMN_NAME_SCENE_MODE);
                String summaryText = getOptionalString(cursor, Constant.SessionEntry.COLUMN_NAME_SUMMARY_TEXT);
                String audioFilePath = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_AUDIO_FILE_PATH));
                String audioFileName = cursor.getString(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_AUDIO_FILE_NAME));
                int state = cursor.getInt(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_STATE));
                int delete = cursor.getInt(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_DELETE));
                long createTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_CREATE_TIME));
                long updateTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.SessionEntry.COLUMN_NAME_UPDATE_TIME));

                SpeechSession speechSession = new SpeechSession();
                speechSession.setId(id);
                speechSession.setUuid(uuid);
                speechSession.setUserId(userId);
                speechSession.setTitle(title);
                speechSession.setFuncType(funcType);
                speechSession.setBizMode(bizMode);
                speechSession.setStartTime(startTime);
                speechSession.setEndTime(endTime);
                speechSession.setDuration(duration);
                speechSession.setLatitude(latitude);
                speechSession.setLongitude(longitude);
                speechSession.setAudioSource(audioSource);
                speechSession.setSceneMode(sceneMode);
                speechSession.setSummaryText(summaryText);
                speechSession.setAudioFilePath(audioFilePath);
                speechSession.setAudioFileName(audioFileName);
                speechSession.setState(state);
                speechSession.setDelete(delete);
                speechSession.setCreateDate(createTime);
                speechSession.setUpdateDate(updateTime);
                speechSessions.add(speechSession);
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return speechSessions;
    }

    public int updateSessionAudioFileName(long sessionId, String fileName) {
        SQLiteDatabase db = getWritableDatabase();

        ContentValues values = new ContentValues();
        values.put(Constant.SessionEntry.COLUMN_NAME_AUDIO_FILE_NAME, fileName);

        String selection = Constant.SessionEntry.COLUMN_NAME_ID + " = ?";
        String[] selectionArgs = {String.valueOf(sessionId)};

        return db.update(
                Constant.SessionEntry.TABLE_NAME,
                values,
                selection,
                selectionArgs
        );
    }

    public int updateSessionAudioInfo(long sessionId, String filePath, String fileName) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(Constant.SessionEntry.COLUMN_NAME_AUDIO_FILE_PATH, filePath);
        values.put(Constant.SessionEntry.COLUMN_NAME_AUDIO_FILE_NAME, fileName);
        values.put(Constant.SessionEntry.COLUMN_NAME_UPDATE_TIME, System.currentTimeMillis());
        return db.update(
                Constant.SessionEntry.TABLE_NAME,
                values,
                Constant.SessionEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(sessionId)}
        );
    }

    public int updateSessionTitle(long sessionId, String title) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(Constant.SessionEntry.COLUMN_NAME_TITLE, title);
        values.put(Constant.SessionEntry.COLUMN_NAME_UPDATE_TIME, System.currentTimeMillis());
        return db.update(
                Constant.SessionEntry.TABLE_NAME,
                values,
                Constant.SessionEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(sessionId)}
        );
    }

    public int updateSessionSummary(long sessionId, String summaryText) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(Constant.SessionEntry.COLUMN_NAME_SUMMARY_TEXT, summaryText);
        values.put(Constant.SessionEntry.COLUMN_NAME_UPDATE_TIME, System.currentTimeMillis());
        return db.update(
                Constant.SessionEntry.TABLE_NAME,
                values,
                Constant.SessionEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(sessionId)}
        );
    }

    public int completeSession(long sessionId, long startTime, long endTime, int state) {
        return completeSession(sessionId, startTime, endTime, Math.max(0L, endTime - startTime), state);
    }

    public int completeSession(long sessionId, long startTime, long endTime, long durationMs, int state) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(Constant.SessionEntry.COLUMN_NAME_END_TIME, endTime);
        values.put(Constant.SessionEntry.COLUMN_NAME_DURATION, Math.max(0L, durationMs));
        values.put(Constant.SessionEntry.COLUMN_NAME_STATE, state);
        values.put(Constant.SessionEntry.COLUMN_NAME_UPDATE_TIME, System.currentTimeMillis());
        return db.update(
                Constant.SessionEntry.TABLE_NAME,
                values,
                Constant.SessionEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(sessionId)}
        );
    }

    public int deleteSession(long sessionId) {
        SQLiteDatabase db = getWritableDatabase();
        // 首先删除与该会话关联的所有消息
        db.delete(Constant.MessageEntry.TABLE_NAME,
                Constant.MessageEntry.COLUMN_NAME_SESSION_ID + " = ?",
                new String[]{String.valueOf(sessionId)});
        // 然后删除会话本身
        return db.delete(Constant.SessionEntry.TABLE_NAME,
                Constant.SessionEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(sessionId)});
    }

    public boolean addMessage(SpeechMessage speechMessage) {
        SQLiteDatabase db = getWritableDatabase();

        ContentValues values = new ContentValues();
        LogUtil.i("SessionId : " + speechMessage.getSessionId());
        values.put(Constant.MessageEntry.COLUMN_NAME_SESSION_ID, speechMessage.getSessionId());
        values.put(Constant.MessageEntry.COLUMN_NAME_SPEAKER, speechMessage.getSpeaker());
        values.put(Constant.MessageEntry.COLUMN_NAME_ORIGINAL_TEXT, speechMessage.getOriginalText());
        values.put(Constant.MessageEntry.COLUMN_NAME_TRANSLATED_TEXT, speechMessage.getTranslatedText());
        values.put(Constant.MessageEntry.COLUMN_NAME_TYPE, speechMessage.getType());
        values.put(Constant.MessageEntry.COLUMN_NAME_CREATE_TIME, System.currentTimeMillis());

        long lineIdx = db.insert(Constant.MessageEntry.TABLE_NAME, null, values);
        return lineIdx != -1;
    }

    public List<SpeechMessage> getMessagesBySessionId(int targetSessionId) {
        SQLiteDatabase db = getReadableDatabase();

        List<SpeechMessage> speechMessages = new ArrayList<>();
        Cursor cursor = null;
        try {
            cursor = db.query(
                    Constant.MessageEntry.TABLE_NAME,   // The table to query
                    null,             // The array of columns to return (pass null to get all)
                    Constant.MessageEntry.COLUMN_NAME_SESSION_ID + " = ?",              // The columns for the WHERE clause
                    new String[]{String.valueOf(targetSessionId)},          // The values for the WHERE clause
                    null,                   // don't group the rows
                    null,                   // don't filter by row groups
                    Constant.MessageEntry.COLUMN_NAME_CREATE_TIME + " DESC"               // The sort order
            );

            while (cursor != null && cursor.getCount() > 0 && cursor.moveToNext()) {
                int id = cursor.getInt(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_ID));
                int sessionId = cursor.getInt(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_SESSION_ID));
                String speaker = cursor.getString(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_SPEAKER));
                String type = cursor.getString(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_TYPE));
                long startTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_START_TIME));
                long endTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_END_TIME));
                long duration = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_DURATION));
                String originalText = cursor.getString(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_ORIGINAL_TEXT));
                String translatedText = cursor.getString(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_TRANSLATED_TEXT));
                int state = cursor.getInt(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_STATE));
                int delete = cursor.getInt(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_DELETE));
                long createTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_CREATE_TIME));
                long updateTime = cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MessageEntry.COLUMN_NAME_UPDATE_TIME));

                SpeechMessage speechMessage = new SpeechMessage();
                speechMessage.setId(id);
                speechMessage.setSessionId(sessionId);
                speechMessage.setSpeaker(speaker);
                speechMessage.setType(type);
                speechMessage.setStartTime(startTime);
                speechMessage.setEndTime(endTime);
                speechMessage.setDuration(duration);
                speechMessage.setOriginalText(originalText);
                speechMessage.setTranslatedText(translatedText);
                speechMessage.setState(state);
                speechMessage.setDelete(delete);
                speechMessage.setCreateDate(createTime);
                speechMessage.setUpdateDate(updateTime);

                speechMessages.add(speechMessage);
            }
        } finally {
            if (null != cursor) {
                cursor.close();
                cursor = null;
            }
        }

        return speechMessages;
    }

    public long createMinutesRecord(MinutesRecord record) {
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();

        ContentValues values = new ContentValues();
        values.put(Constant.MinutesEntry.COLUMN_NAME_UUID, record.getUuid());
        values.put(Constant.MinutesEntry.COLUMN_NAME_TITLE, record.getTitle());
        values.put(Constant.MinutesEntry.COLUMN_NAME_START_TIME, record.getStartTime());
        values.put(Constant.MinutesEntry.COLUMN_NAME_END_TIME, record.getEndTime());
        values.put(Constant.MinutesEntry.COLUMN_NAME_DURATION, record.getDuration());
        values.put(Constant.MinutesEntry.COLUMN_NAME_AUDIO_FILE_PATH, record.getAudioFilePath());
        values.put(Constant.MinutesEntry.COLUMN_NAME_AUDIO_FILE_NAME, record.getAudioFileName());
        values.put(Constant.MinutesEntry.COLUMN_NAME_TRANSCRIBE_STATUS, record.getTranscribeStatus());
        values.put(Constant.MinutesEntry.COLUMN_NAME_TRANSCRIBE_TEXT, record.getTranscribeText());
        values.put(Constant.MinutesEntry.COLUMN_NAME_SUMMARY_STATUS, record.getSummaryStatus());
        values.put(Constant.MinutesEntry.COLUMN_NAME_SUMMARY_TEXT, record.getSummaryText());
        values.put(Constant.MinutesEntry.COLUMN_NAME_STATE, record.getState());
        values.put(Constant.MinutesEntry.COLUMN_NAME_CREATE_TIME, record.getCreateDate() > 0 ? record.getCreateDate() : now);
        values.put(Constant.MinutesEntry.COLUMN_NAME_UPDATE_TIME, record.getUpdateDate() > 0 ? record.getUpdateDate() : now);

        return db.insert(Constant.MinutesEntry.TABLE_NAME, null, values);
    }

    public List<MinutesRecord> getMinutesRecords() {
        SQLiteDatabase db = getReadableDatabase();
        List<MinutesRecord> records = new ArrayList<>();
        Cursor cursor = null;
        try {
            cursor = db.query(
                    Constant.MinutesEntry.TABLE_NAME,
                    null,
                    null,
                    null,
                    null,
                    null,
                    Constant.MinutesEntry.COLUMN_NAME_CREATE_TIME + " DESC"
            );
            while (cursor != null && cursor.moveToNext()) {
                records.add(buildMinutesRecord(cursor));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return records;
    }

    public MinutesRecord getMinutesRecordById(long recordId) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.query(
                    Constant.MinutesEntry.TABLE_NAME,
                    null,
                    Constant.MinutesEntry.COLUMN_NAME_ID + " = ?",
                    new String[]{String.valueOf(recordId)},
                    null,
                    null,
                    null,
                    "1"
            );
            if (cursor != null && cursor.moveToFirst()) {
                return buildMinutesRecord(cursor);
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return null;
    }

    public int updateMinutesTexts(long recordId,
                                  int transcribeStatus,
                                  String transcribeText,
                                  int summaryStatus,
                                  String summaryText) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(Constant.MinutesEntry.COLUMN_NAME_TRANSCRIBE_STATUS, transcribeStatus);
        values.put(Constant.MinutesEntry.COLUMN_NAME_TRANSCRIBE_TEXT, transcribeText);
        values.put(Constant.MinutesEntry.COLUMN_NAME_SUMMARY_STATUS, summaryStatus);
        values.put(Constant.MinutesEntry.COLUMN_NAME_SUMMARY_TEXT, summaryText);
        values.put(Constant.MinutesEntry.COLUMN_NAME_UPDATE_TIME, System.currentTimeMillis());
        return db.update(
                Constant.MinutesEntry.TABLE_NAME,
                values,
                Constant.MinutesEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(recordId)}
        );
    }

    public int updateMinutesTitle(long recordId, String title) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(Constant.MinutesEntry.COLUMN_NAME_TITLE, title);
        values.put(Constant.MinutesEntry.COLUMN_NAME_UPDATE_TIME, System.currentTimeMillis());
        return db.update(
                Constant.MinutesEntry.TABLE_NAME,
                values,
                Constant.MinutesEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(recordId)}
        );
    }

    public int updateMinutesTranscribe(long recordId, int transcribeStatus, String transcribeText) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(Constant.MinutesEntry.COLUMN_NAME_TRANSCRIBE_STATUS, transcribeStatus);
        values.put(Constant.MinutesEntry.COLUMN_NAME_TRANSCRIBE_TEXT, transcribeText);
        values.put(Constant.MinutesEntry.COLUMN_NAME_UPDATE_TIME, System.currentTimeMillis());
        return db.update(
                Constant.MinutesEntry.TABLE_NAME,
                values,
                Constant.MinutesEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(recordId)}
        );
    }

    public long createMinutesTranscriptItem(MinutesTranscriptItem item) {
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        ContentValues values = new ContentValues();
        values.put(Constant.MinutesTranscriptEntry.COLUMN_NAME_MINUTES_ID, item.getMinutesId());
        values.put(Constant.MinutesTranscriptEntry.COLUMN_NAME_SEQ, item.getSeq());
        values.put(Constant.MinutesTranscriptEntry.COLUMN_NAME_TEXT, item.getText());
        values.put(Constant.MinutesTranscriptEntry.COLUMN_NAME_IS_FINAL, item.isFinal() ? 1 : 0);
        values.put(Constant.MinutesTranscriptEntry.COLUMN_NAME_START_TIME, item.getStartTime());
        values.put(Constant.MinutesTranscriptEntry.COLUMN_NAME_END_TIME, item.getEndTime());
        values.put(
                Constant.MinutesTranscriptEntry.COLUMN_NAME_CREATE_TIME,
                item.getCreateDate() > 0 ? item.getCreateDate() : now
        );
        values.put(
                Constant.MinutesTranscriptEntry.COLUMN_NAME_UPDATE_TIME,
                item.getUpdateDate() > 0 ? item.getUpdateDate() : now
        );
        return db.insert(Constant.MinutesTranscriptEntry.TABLE_NAME, null, values);
    }

    public int updateMinutesTranscriptItem(long itemId, String text, boolean isFinal) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(Constant.MinutesTranscriptEntry.COLUMN_NAME_TEXT, text);
        values.put(Constant.MinutesTranscriptEntry.COLUMN_NAME_IS_FINAL, isFinal ? 1 : 0);
        values.put(Constant.MinutesTranscriptEntry.COLUMN_NAME_UPDATE_TIME, System.currentTimeMillis());
        return db.update(
                Constant.MinutesTranscriptEntry.TABLE_NAME,
                values,
                Constant.MinutesTranscriptEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(itemId)}
        );
    }

    public List<MinutesTranscriptItem> getMinutesTranscriptItems(long recordId) {
        SQLiteDatabase db = getReadableDatabase();
        List<MinutesTranscriptItem> items = new ArrayList<>();
        Cursor cursor = null;
        try {
            cursor = db.query(
                    Constant.MinutesTranscriptEntry.TABLE_NAME,
                    null,
                    Constant.MinutesTranscriptEntry.COLUMN_NAME_MINUTES_ID + " = ?",
                    new String[]{String.valueOf(recordId)},
                    null,
                    null,
                    Constant.MinutesTranscriptEntry.COLUMN_NAME_SEQ + " ASC, "
                            + Constant.MinutesTranscriptEntry.COLUMN_NAME_ID + " ASC"
            );
            while (cursor != null && cursor.moveToNext()) {
                items.add(buildMinutesTranscriptItem(cursor));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return items;
    }

    public int deleteMinutesTranscriptItems(long recordId) {
        SQLiteDatabase db = getWritableDatabase();
        return db.delete(
                Constant.MinutesTranscriptEntry.TABLE_NAME,
                Constant.MinutesTranscriptEntry.COLUMN_NAME_MINUTES_ID + " = ?",
                new String[]{String.valueOf(recordId)}
        );
    }

    public int completeMinutesRecord(long recordId, long startTime, long endTime, int state) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(Constant.MinutesEntry.COLUMN_NAME_END_TIME, endTime);
        values.put(Constant.MinutesEntry.COLUMN_NAME_DURATION, Math.max(0L, endTime - startTime));
        values.put(Constant.MinutesEntry.COLUMN_NAME_STATE, state);
        values.put(Constant.MinutesEntry.COLUMN_NAME_UPDATE_TIME, System.currentTimeMillis());
        return db.update(
                Constant.MinutesEntry.TABLE_NAME,
                values,
                Constant.MinutesEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(recordId)}
        );
    }

    public int deleteMinutesRecord(long recordId) {
        SQLiteDatabase db = getWritableDatabase();
        deleteMinutesTranscriptItems(recordId);
        return db.delete(
                Constant.MinutesEntry.TABLE_NAME,
                Constant.MinutesEntry.COLUMN_NAME_ID + " = ?",
                new String[]{String.valueOf(recordId)}
        );
    }

    private MinutesRecord buildMinutesRecord(Cursor cursor) {
        MinutesRecord record = new MinutesRecord();
        record.setId(cursor.getInt(cursor.getColumnIndexOrThrow(Constant.MinutesEntry.COLUMN_NAME_ID)));
        record.setUuid(getOptionalString(cursor, Constant.MinutesEntry.COLUMN_NAME_UUID));
        record.setTitle(getOptionalString(cursor, Constant.MinutesEntry.COLUMN_NAME_TITLE));
        record.setStartTime(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesEntry.COLUMN_NAME_START_TIME)));
        record.setEndTime(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesEntry.COLUMN_NAME_END_TIME)));
        record.setDuration(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesEntry.COLUMN_NAME_DURATION)));
        record.setAudioFilePath(getOptionalString(cursor, Constant.MinutesEntry.COLUMN_NAME_AUDIO_FILE_PATH));
        record.setAudioFileName(getOptionalString(cursor, Constant.MinutesEntry.COLUMN_NAME_AUDIO_FILE_NAME));
        record.setTranscribeStatus(cursor.getInt(cursor.getColumnIndexOrThrow(Constant.MinutesEntry.COLUMN_NAME_TRANSCRIBE_STATUS)));
        record.setTranscribeText(getOptionalString(cursor, Constant.MinutesEntry.COLUMN_NAME_TRANSCRIBE_TEXT));
        record.setSummaryStatus(cursor.getInt(cursor.getColumnIndexOrThrow(Constant.MinutesEntry.COLUMN_NAME_SUMMARY_STATUS)));
        record.setSummaryText(getOptionalString(cursor, Constant.MinutesEntry.COLUMN_NAME_SUMMARY_TEXT));
        record.setState(cursor.getInt(cursor.getColumnIndexOrThrow(Constant.MinutesEntry.COLUMN_NAME_STATE)));
        record.setCreateDate(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesEntry.COLUMN_NAME_CREATE_TIME)));
        record.setUpdateDate(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesEntry.COLUMN_NAME_UPDATE_TIME)));
        return record;
    }

    private MinutesTranscriptItem buildMinutesTranscriptItem(Cursor cursor) {
        MinutesTranscriptItem item = new MinutesTranscriptItem();
        item.setId(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesTranscriptEntry.COLUMN_NAME_ID)));
        item.setMinutesId(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesTranscriptEntry.COLUMN_NAME_MINUTES_ID)));
        item.setSeq(cursor.getInt(cursor.getColumnIndexOrThrow(Constant.MinutesTranscriptEntry.COLUMN_NAME_SEQ)));
        item.setText(getOptionalString(cursor, Constant.MinutesTranscriptEntry.COLUMN_NAME_TEXT));
        item.setFinal(cursor.getInt(cursor.getColumnIndexOrThrow(Constant.MinutesTranscriptEntry.COLUMN_NAME_IS_FINAL)) == 1);
        item.setStartTime(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesTranscriptEntry.COLUMN_NAME_START_TIME)));
        item.setEndTime(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesTranscriptEntry.COLUMN_NAME_END_TIME)));
        item.setCreateDate(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesTranscriptEntry.COLUMN_NAME_CREATE_TIME)));
        item.setUpdateDate(cursor.getLong(cursor.getColumnIndexOrThrow(Constant.MinutesTranscriptEntry.COLUMN_NAME_UPDATE_TIME)));
        return item;
    }

    private String getOptionalString(Cursor cursor, String columnName) {
        int index = cursor.getColumnIndex(columnName);
        if (index < 0) {
            return null;
        }
        return cursor.getString(index);
    }

    private void addColumnIfMissing(SQLiteDatabase db, String tableName, String columnName, String type) {
        if (columnExists(db, tableName, columnName)) {
            return;
        }
        try {
            db.execSQL("ALTER TABLE " + tableName + " ADD COLUMN " + columnName + " " + type);
        } catch (SQLiteException e) {
            LogUtil.w("addColumnIfMissing failed table=" + tableName + ", column=" + columnName + ", err=" + e.getMessage());
        }
    }

    private boolean columnExists(SQLiteDatabase db, String tableName, String columnName) {
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("PRAGMA table_info(" + tableName + ")", null);
            int nameIndex = cursor.getColumnIndex("name");
            while (cursor.moveToNext()) {
                if (nameIndex >= 0 && columnName.equals(cursor.getString(nameIndex))) {
                    return true;
                }
            }
        } catch (Exception e) {
            LogUtil.w("columnExists failed table=" + tableName + ", column=" + columnName + ", err=" + e.getMessage());
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return false;
    }

    private void createTableIfMissing(SQLiteDatabase db, String tableName, String createSql) {
        if (tableExists(db, tableName)) {
            return;
        }
        try {
            db.execSQL(createSql);
        } catch (SQLiteException e) {
            LogUtil.w("createTableIfMissing failed table=" + tableName + ", err=" + e.getMessage());
        }
    }

    private boolean tableExists(SQLiteDatabase db, String tableName) {
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                    new String[]{tableName}
            );
            return cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            LogUtil.w("tableExists failed table=" + tableName + ", err=" + e.getMessage());
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return false;
    }
}
