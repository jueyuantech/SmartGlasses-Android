package com.jytekai.floatair.device.core.runtime.biz;

import java.util.HashMap;

public class FABizEnvelope {
    private Integer id;
    private Payload payload;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Payload getPayload() {
        return payload;
    }

    public void setPayload(Payload payload) {
        this.payload = payload;
    }

    public static FABizEnvelope createReliableRequest(int appId, int seq, String biz, String cmd, Object data) {
        Payload payload = new Payload();
        payload.setSeq(seq);
        payload.setType(FABizConstants.MSG_TYPE_DATA_RELIABLE);
        payload.setBiz(biz);
        payload.setCmd(cmd);
        payload.setData(data);

        FABizEnvelope envelope = new FABizEnvelope();
        envelope.setId(appId);
        envelope.setPayload(payload);
        return envelope;
    }

    public static FABizEnvelope createBusinessAck(int appId, int seq, String biz, String cmd) {
        Payload payload = new Payload();
        payload.setSeq(seq);
        payload.setType(FABizConstants.MSG_TYPE_ACK);
        payload.setBiz(biz);
        payload.setCmd(cmd);
        payload.setData(new HashMap<String, Object>());

        FABizEnvelope envelope = new FABizEnvelope();
        envelope.setId(appId);
        envelope.setPayload(payload);
        return envelope;
    }

    public static class Payload {
        private Integer seq;
        private Integer type;
        private String biz;
        private String cmd;
        private Object data;

        public Integer getSeq() {
            return seq;
        }

        public void setSeq(Integer seq) {
            this.seq = seq;
        }

        public Integer getType() {
            return type;
        }

        public void setType(Integer type) {
            this.type = type;
        }

        public String getBiz() {
            return biz;
        }

        public void setBiz(String biz) {
            this.biz = biz;
        }

        public String getCmd() {
            return cmd;
        }

        public void setCmd(String cmd) {
            this.cmd = cmd;
        }

        public Object getData() {
            return data;
        }

        public void setData(Object data) {
            this.data = data;
        }
    }
}
