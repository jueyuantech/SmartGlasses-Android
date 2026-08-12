package com.jueyuantech.glasses.scene.minutes;

// 会议纪要单条会话的数据模型，和 minutes 表结构一一对应。
public class MinutesRecord {
    public static final int RESULT_STATUS_IDLE = 0;
    public static final int RESULT_STATUS_TODO = 1;
    public static final int RESULT_STATUS_PROCESSING = 2;
    public static final int RESULT_STATUS_COMPLETED = 3;

    public static final int STATE_RECORDING = 0;
    public static final int STATE_COMPLETED = 1;
    public static final int STATE_ERROR = -1;

    private int id;
    private String uuid;
    private String title;
    private long startTime;
    private long endTime;
    private long duration;
    private String audioFilePath;
    private String audioFileName;
    private int transcribeStatus;
    private String transcribeText;
    private int summaryStatus;
    private String summaryText;
    private int state;
    private long createDate;
    private long updateDate;

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getUuid() {
        return uuid;
    }

    public void setUuid(String uuid) {
        this.uuid = uuid;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public long getStartTime() {
        return startTime;
    }

    public void setStartTime(long startTime) {
        this.startTime = startTime;
    }

    public long getEndTime() {
        return endTime;
    }

    public void setEndTime(long endTime) {
        this.endTime = endTime;
    }

    public long getDuration() {
        return duration;
    }

    public void setDuration(long duration) {
        this.duration = duration;
    }

    public String getAudioFilePath() {
        return audioFilePath;
    }

    public void setAudioFilePath(String audioFilePath) {
        this.audioFilePath = audioFilePath;
    }

    public String getAudioFileName() {
        return audioFileName;
    }

    public void setAudioFileName(String audioFileName) {
        this.audioFileName = audioFileName;
    }

    public int getTranscribeStatus() {
        return transcribeStatus;
    }

    public void setTranscribeStatus(int transcribeStatus) {
        this.transcribeStatus = transcribeStatus;
    }

    public String getTranscribeText() {
        return transcribeText;
    }

    public void setTranscribeText(String transcribeText) {
        this.transcribeText = transcribeText;
    }

    public int getSummaryStatus() {
        return summaryStatus;
    }

    public void setSummaryStatus(int summaryStatus) {
        this.summaryStatus = summaryStatus;
    }

    public String getSummaryText() {
        return summaryText;
    }

    public void setSummaryText(String summaryText) {
        this.summaryText = summaryText;
    }

    public int getState() {
        return state;
    }

    public void setState(int state) {
        this.state = state;
    }

    public long getCreateDate() {
        return createDate;
    }

    public void setCreateDate(long createDate) {
        this.createDate = createDate;
    }

    public long getUpdateDate() {
        return updateDate;
    }

    public void setUpdateDate(long updateDate) {
        this.updateDate = updateDate;
    }
}
