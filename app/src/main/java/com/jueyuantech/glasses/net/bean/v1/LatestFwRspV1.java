package com.jueyuantech.glasses.net.bean.v1;

public class LatestFwRspV1 {

    /**
     * msg : 操作成功
     * code : 200
     * data : {"id":202,"verCode":10926,"verName":"V1.2.2","description":"temp build","fileSize":0,"fileMd5":""}
     */

    private String msg;
    private int code;
    private LatestFwInfoV1 data;

    public String getMsg() {
        return msg;
    }

    public void setMsg(String msg) {
        this.msg = msg;
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public LatestFwInfoV1 getData() {
        return data;
    }

    public void setData(LatestFwInfoV1 data) {
        this.data = data;
    }
}
