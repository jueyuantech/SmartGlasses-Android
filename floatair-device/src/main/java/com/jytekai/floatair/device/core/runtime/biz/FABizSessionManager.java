package com.jytekai.floatair.device.core.runtime.biz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jytekai.floatair.device.core.FAErrorCodes;
import com.jytekai.floatair.device.log.FALog;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

public class FABizSessionManager {
    private static final String TAG = "FABizSession";
    private static final ObjectMapper LOG_MAPPER = new ObjectMapper();
    private static final long DEFAULT_BIZ_TIMEOUT_MS = 5_000L;

    private final Map<Integer, Transaction> transactionMap = new ConcurrentHashMap<>();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable runnable) {
            return new Thread(runnable, "FA-Biz-Session");
        }
    });

    public void startTransaction(FABizEnvelope envelope, FABizSessionCallback callback) {
        startTransaction(envelope, callback, DEFAULT_BIZ_TIMEOUT_MS);
    }

    public void startTransaction(FABizEnvelope envelope, FABizSessionCallback callback, long timeoutMs) {
        if (callback == null) {
            return;
        }
        if (envelope == null || envelope.getPayload() == null || envelope.getPayload().getSeq() == null) {
            FALog.w(TAG, "skip startTransaction because envelope/seq is invalid");
            return;
        }

        int seq = envelope.getPayload().getSeq();
        Transaction transaction = new Transaction(
                seq,
                envelope.getId(),
                envelope.getPayload().getType(),
                envelope.getPayload().getBiz(),
                envelope.getPayload().getCmd(),
                envelope.getPayload().getData(),
                callback);
        transactionMap.put(seq, transaction);
        FALog.d(TAG, "start " + describeTransaction(transaction));

        long actualTimeoutMs = timeoutMs > 0 ? timeoutMs : DEFAULT_BIZ_TIMEOUT_MS;
        ScheduledFuture<?> future = executor.schedule(new Runnable() {
            @Override
            public void run() {
                handleBizTimeout(seq);
            }
        }, actualTimeoutMs, TimeUnit.MILLISECONDS);
        transaction.setFuture(future);
    }

    public void notifyDelivered(int seq) {
        Transaction transaction = transactionMap.get(seq);
        if (transaction != null && transaction.callback != null) {
            FALog.i(TAG, "delivered " + describeTransaction(transaction));
            transaction.callback.onDelivered();
        }
    }

    public void notifyError(int seq, int code, String message) {
        Transaction transaction = transactionMap.remove(seq);
        if (transaction == null) {
            return;
        }
        transaction.cancelTimer();
        if (transaction.callback != null) {
            FALog.w(TAG, "error " + describeTransaction(transaction) + " code=" + code + " msg=" + message);
            transaction.callback.onError(code, message);
        }
    }

    public boolean dispatch(FABizEnvelope envelope) {
        if (envelope == null || envelope.getPayload() == null) {
            return false;
        }

        FABizEnvelope.Payload payload = envelope.getPayload();
        Integer payloadType = payload.getType();
        if (payloadType == null) {
            return false;
        }

        if (payloadType == FABizConstants.MSG_TYPE_DATA_RELIABLE
                || payloadType == FABizConstants.MSG_TYPE_DATA_UNRELIABLE) {
            return false;
        }

        if (payloadType != FABizConstants.MSG_TYPE_ACK && payloadType != FABizConstants.MSG_TYPE_NAK) {
            return false;
        }

        Integer seq = payload.getSeq();
        if (seq == null) {
            return true;
        }

        Transaction transaction = transactionMap.remove(seq);
        if (transaction == null) {
            return false;
        }

        transaction.cancelTimer();
        if (transaction.callback != null) {
            if (payloadType == FABizConstants.MSG_TYPE_ACK) {
                FALog.i(TAG, "success " + describeTransaction(transaction)
                        + " responseType=" + payloadTypeToName(payloadType)
                        + describeResponse(envelope));
                transaction.callback.onSuccess(envelope);
            } else {
                FALog.w(TAG, "nak " + describeTransaction(transaction)
                        + " responseType=" + payloadTypeToName(payloadType)
                        + describeResponse(envelope));
                Object responseData = envelope.getPayload().getData();
                Integer responseCode = extractResponseCode(responseData);
                String responseMessage = extractResponseMessage(responseData);
                transaction.callback.onError(
                        responseCode != null ? responseCode : FAErrorCodes.BIZ_RESPONSE_ERROR,
                        responseMessage != null ? responseMessage : "Business NAK");
            }
        }
        return true;
    }

    public void clear() {
        for (Transaction transaction : transactionMap.values()) {
            if (transaction != null) {
                transaction.cancelTimer();
            }
        }
        transactionMap.clear();
    }

    private void handleBizTimeout(int seq) {
        Transaction transaction = transactionMap.remove(seq);
        if (transaction != null && transaction.callback != null) {
            FALog.w(TAG, "timeout " + describeTransaction(transaction));
            transaction.callback.onError(FAErrorCodes.BIZ_TIMEOUT, "Business Response Timeout");
        }
    }

    private String describeTransaction(Transaction transaction) {
        if (transaction == null) {
            return "tx=null";
        }
        return "seq=" + transaction.seq
                + " appId=" + transaction.appId
                + " type=" + payloadTypeToName(transaction.payloadType)
                + " biz=" + transaction.biz
                + " cmd=" + transaction.cmd
                + " data=" + abbreviate(transaction.requestData);
    }

    private String describeResponse(FABizEnvelope envelope) {
        if (envelope == null || envelope.getPayload() == null) {
            return " responseData=null";
        }
        Object responseData = envelope.getPayload().getData();
        String responseMessage = extractResponseMessage(responseData);
        String summary = " responseData=" + abbreviate(responseData);
        if (responseMessage != null) {
            summary += " responseMsg=" + responseMessage;
        }
        return summary;
    }

    private String extractResponseMessage(Object data) {
        if (data == null) {
            return null;
        }
        if (data instanceof CharSequence) {
            return abbreviate(data);
        }
        if (!(data instanceof Map<?, ?>)) {
            return null;
        }

        Map<?, ?> map = (Map<?, ?>) data;
        Object message = firstNonNull(
                map.get("message"),
                map.get("msg"),
                map.get("errorMessage"),
                map.get("errorMsg"),
                map.get("reason"),
                map.get("detail"),
                map.get("desc"));
        return message == null ? null : abbreviate(message);
    }

    private Integer extractResponseCode(Object data) {
        if (!(data instanceof Map<?, ?>)) {
            return null;
        }
        Object code = ((Map<?, ?>) data).get("code");
        if (code instanceof Number) {
            return ((Number) code).intValue();
        }
        if (code instanceof String) {
            try {
                return Integer.parseInt((String) code);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Object firstNonNull(Object... values) {
        if (values == null) {
            return null;
        }
        for (Object value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String abbreviate(Object value) {
        if (value == null) {
            return "null";
        }
        String text = stringify(value);
        if (text.length() <= 200) {
            return text;
        }
        return text.substring(0, 200) + "...";
    }

    private String stringify(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof CharSequence) {
            return String.valueOf(value);
        }
        try {
            return LOG_MAPPER.writeValueAsString(value);
        } catch (Exception ignored) {
            return String.valueOf(value);
        }
    }

    private String payloadTypeToName(Integer payloadType) {
        if (payloadType == null) {
            return "null";
        }
        switch (payloadType) {
            case FABizConstants.MSG_TYPE_DATA_RELIABLE:
                return "DATA_RELIABLE";
            case FABizConstants.MSG_TYPE_DATA_UNRELIABLE:
                return "DATA_UNRELIABLE";
            case FABizConstants.MSG_TYPE_ACK:
                return "ACK";
            case FABizConstants.MSG_TYPE_NAK:
                return "NAK";
            default:
                return String.valueOf(payloadType);
        }
    }

    private static class Transaction {
        private final int seq;
        private final Integer appId;
        private final Integer payloadType;
        private final String biz;
        private final String cmd;
        private final Object requestData;
        private final FABizSessionCallback callback;
        private ScheduledFuture<?> future;

        Transaction(int seq, Integer appId, Integer payloadType, String biz, String cmd, Object requestData,
                    FABizSessionCallback callback) {
            this.seq = seq;
            this.appId = appId;
            this.payloadType = payloadType;
            this.biz = biz;
            this.cmd = cmd;
            this.requestData = requestData;
            this.callback = callback;
        }

        void setFuture(ScheduledFuture<?> future) {
            this.future = future;
        }

        void cancelTimer() {
            if (future != null) {
                future.cancel(false);
                future = null;
            }
        }
    }
}
