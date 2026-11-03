package com.jueyuantech.glasses.scene.ota;

/**
 * 单次上传事务的结果汇总（由 App 侧上传事务编排填充；SDK 只提供设备协议原子能力，不返回本类型）。
 */
public final class OtaUploadResult {
    public int sessionId = -1;
    public int segPrepareStatus = -1;
    public int setBundleMd5Status = -1;
    public int openStatus = -1;
    public int writeAckStatus = -1;
    public int closeStatus = -1;
    public long openedSize;
    public long writtenBytes;
    public String remotePath = "";
    public boolean skipped;
    public boolean openBusyResetUsed;
}
