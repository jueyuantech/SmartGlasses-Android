package com.jytekai.floatair.device.core.runtime.biz;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.msgpack.jackson.dataformat.MessagePackFactory;

public class FABizCodec {
    private final ObjectMapper msgPackMapper;
    private final ObjectMapper jsonMapper;

    public FABizCodec() {
        msgPackMapper = new ObjectMapper(new MessagePackFactory());
        msgPackMapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);

        jsonMapper = new ObjectMapper();
        jsonMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    public byte[] encode(FABizEnvelope envelope) throws Exception {
        return msgPackMapper.writeValueAsBytes(envelope);
    }

    public FABizEnvelope decode(byte[] payloadBytes) throws Exception {
        return msgPackMapper.readValue(payloadBytes, FABizEnvelope.class);
    }

    public <T> T convertData(Object data, Class<T> targetClass) {
        if (data == null) {
            return null;
        }
        try {
            return jsonMapper.convertValue(data, targetClass);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public <T> T convertData(Object data, TypeReference<T> targetType) {
        if (data == null) {
            return null;
        }
        try {
            return jsonMapper.convertValue(data, targetType);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
