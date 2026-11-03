package com.jueyuantech.glasses.net.bean.v2;

public class LatestFwRspV2 {

    private String msg;
    private int code;
    private LatestFwInfoV2 data;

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

    public LatestFwInfoV2 getData() {
        return data;
    }

    public void setData(LatestFwInfoV2 data) {
        this.data = data;
    }
}
