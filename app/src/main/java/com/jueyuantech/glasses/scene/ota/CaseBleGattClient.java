package com.jueyuantech.glasses.scene.ota;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;
import android.os.ParcelUuid;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.util.LogUtil;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class CaseBleGattClient {
    private static final int DESIRED_MTU = 517;
    private static final int BLE_ATT_HEADER_SIZE = 3;
    private static final int UPLOAD_PACKET_HEADER_SIZE = 12;

    public interface Listener {
        void onReady();

        void onDisconnected(@NonNull String reason);

        void onEvent(@NonNull JSONObject payload, @NonNull String raw);

        void onError(@NonNull String error);
    }

    public static final UUID SERVICE_UUID = UUID.fromString("55a60000-1ba3-cd8f-f34b-1af777568d10");
    public static final UUID CMD_UUID = UUID.fromString("55a60001-1ba3-cd8f-f34b-1af777568d10");
    public static final UUID EVT_UUID = UUID.fromString("55a60002-1ba3-cd8f-f34b-1af777568d10");
    public static final UUID DATA_UUID = UUID.fromString("55a60003-1ba3-cd8f-f34b-1af777568d10");
    public static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private final Context appContext;
    private final Listener listener;

    @Nullable
    private BluetoothGatt bluetoothGatt;
    @Nullable
    private BluetoothGattCharacteristic commandCharacteristic;
    @Nullable
    private BluetoothGattCharacteristic eventCharacteristic;
    @Nullable
    private BluetoothGattCharacteristic dataCharacteristic;

    @Nullable
    private CountDownLatch writeLatch;
    private volatile boolean writeSuccess;
    private volatile boolean ready;
    private volatile boolean closed;
    private volatile boolean mtuRequested;
    private volatile int negotiatedMtu = 23;

    private static final int MAX_EVENT_BUFFER_CHARS = 64 * 1024;
    private final Object eventBufferLock = new Object();
    private final StringBuilder eventBuffer = new StringBuilder(512);

    @Nullable
    private CountDownLatch readLatch;
    private volatile boolean readSuccess;
    @Nullable
    private volatile byte[] lastReadValue;

    public CaseBleGattClient(@NonNull Context context, @NonNull Listener listener) {
        appContext = context.getApplicationContext();
        this.listener = listener;
    }

    public boolean isReady() {
        return ready;
    }

    public int getNegotiatedMtu() {
        return negotiatedMtu;
    }

    public int getRecommendedUploadPayloadSize() {
        return Math.max(8, negotiatedMtu - BLE_ATT_HEADER_SIZE - UPLOAD_PACKET_HEADER_SIZE);
    }

    @SuppressLint("MissingPermission")
    public void connect(@NonNull String address) {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            notifyError("Bluetooth adapter unavailable");
            return;
        }
        BluetoothDevice device;
        try {
            device = adapter.getRemoteDevice(address);
        } catch (IllegalArgumentException error) {
            notifyError("Invalid BLE address: " + address);
            return;
        }
        closed = false;
        ready = false;
        mtuRequested = false;
        negotiatedMtu = 23;
        resetEventBuffer();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            bluetoothGatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        } else {
            bluetoothGatt = device.connectGatt(appContext, false, gattCallback);
        }
        if (bluetoothGatt == null) {
            notifyError("connectGatt returned null");
        }
    }

    @SuppressLint("MissingPermission")
    public boolean writeCommand(@NonNull String command, long timeoutMs) {
        return writeCharacteristic(commandCharacteristic,
                command.getBytes(StandardCharsets.UTF_8),
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
                true,
                timeoutMs);
    }

    @SuppressLint("MissingPermission")
    public boolean writeData(@NonNull byte[] packet, long timeoutMs) {
        // Use write-no-response on the bulk data path to improve OTA throughput.
        return writeCharacteristic(dataCharacteristic,
                packet,
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
                false,
                timeoutMs);
    }

    @SuppressLint("MissingPermission")
    public void close() {
        closed = true;
        ready = false;
        resetEventBuffer();
        BluetoothGatt gatt = bluetoothGatt;
        bluetoothGatt = null;
        commandCharacteristic = null;
        eventCharacteristic = null;
        dataCharacteristic = null;
        writeSuccess = false;
        readSuccess = false;
        lastReadValue = null;
        CountDownLatch latch = writeLatch;
        if (latch != null) {
            latch.countDown();
        }
        CountDownLatch rl = readLatch;
        if (rl != null) {
            rl.countDown();
        }
        if (gatt != null) {
            try {
                gatt.disconnect();
            } catch (Exception ignore) {
            }
            try {
                gatt.close();
            } catch (Exception ignore) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    private boolean writeCharacteristic(@Nullable BluetoothGattCharacteristic characteristic,
                                        @NonNull byte[] data,
                                        int writeType,
                                        boolean waitForCallback,
                                        long timeoutMs) {
        BluetoothGatt gatt = bluetoothGatt;
        if (gatt == null || characteristic == null || !ready) {
            notifyError("BLE characteristic not ready");
            return false;
        }
        CountDownLatch localLatch = waitForCallback ? new CountDownLatch(1) : null;
        writeLatch = localLatch;
        writeSuccess = !waitForCallback;
        characteristic.setWriteType(writeType);
        characteristic.setValue(data);
        long deadline = System.currentTimeMillis() + timeoutMs;
        boolean started = gatt.writeCharacteristic(characteristic);
        while (!started && !waitForCallback && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(4L);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                writeLatch = null;
                notifyError("GATT write interrupted");
                return false;
            }
            started = gatt.writeCharacteristic(characteristic);
        }
        if (!started) {
            writeLatch = null;
            notifyError("writeCharacteristic failed to start");
            return false;
        }
        if (!waitForCallback) {
            writeLatch = null;
            return true;
        }
        try {
            boolean completed = localLatch.await(timeoutMs, TimeUnit.MILLISECONDS);
            writeLatch = null;
            if (!completed) {
                notifyError("GATT write timeout");
                return false;
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            writeLatch = null;
            notifyError("GATT write interrupted");
            return false;
        }
        return writeSuccess;
    }

    @SuppressLint("MissingPermission")
    @Nullable
    public String readLastEventRaw(long timeoutMs) {
        BluetoothGatt gatt = bluetoothGatt;
        BluetoothGattCharacteristic chr = eventCharacteristic;
        if (gatt == null || chr == null || !ready) {
            notifyError("BLE characteristic not ready");
            return null;
        }
        CountDownLatch localLatch = new CountDownLatch(1);
        readLatch = localLatch;
        readSuccess = false;
        lastReadValue = null;
        boolean started = gatt.readCharacteristic(chr);
        if (!started) {
            readLatch = null;
            notifyError("readCharacteristic failed to start");
            return null;
        }
        try {
            boolean completed = localLatch.await(timeoutMs, TimeUnit.MILLISECONDS);
            readLatch = null;
            if (!completed) {
                notifyError("GATT read timeout");
                return null;
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            readLatch = null;
            notifyError("GATT read interrupted");
            return null;
        }
        if (!readSuccess || lastReadValue == null) {
            return null;
        }
        return new String(lastReadValue, StandardCharsets.UTF_8);
    }

    private void handleCharacteristicChanged(@Nullable BluetoothGattCharacteristic characteristic, @Nullable byte[] value) {
        if (characteristic == null || value == null || !EVT_UUID.equals(characteristic.getUuid())) {
            return;
        }
        String chunk = new String(value, StandardCharsets.UTF_8);
        List<String> objects = appendAndExtractJsonObjects(chunk);
        if (objects == null || objects.isEmpty()) {
            return;
        }
        for (int i = 0, n = objects.size(); i < n; i++) {
            String raw = objects.get(i);
            try {
                JSONObject payload = new JSONObject(raw);
                listener.onEvent(payload, raw);
            } catch (Exception error) {
                LogUtil.e("CaseBleGattClient invalid json: " + raw);
            }
        }
    }

    private void resetEventBuffer() {
        synchronized (eventBufferLock) {
            eventBuffer.setLength(0);
        }
    }

    @Nullable
    private List<String> appendAndExtractJsonObjects(@NonNull String chunk) {
        if (chunk.isEmpty()) return null;
        ArrayList<String> out = null;
        synchronized (eventBufferLock) {
            if (eventBuffer.length() > MAX_EVENT_BUFFER_CHARS) {
                eventBuffer.setLength(0);
            }
            eventBuffer.append(chunk);
            int len = eventBuffer.length();
            int start = -1;
            int depth = 0;
            boolean inString = false;
            boolean escape = false;
            int consumed = 0;
            for (int i = 0; i < len; i++) {
                char c = eventBuffer.charAt(i);
                if (depth == 0 && start < 0) {
                    if (c == '{') {
                        start = i;
                        depth = 1;
                    } else {
                        consumed = i + 1;
                    }
                    continue;
                }
                if (inString) {
                    if (escape) {
                        escape = false;
                    } else if (c == '\\') {
                        escape = true;
                    } else if (c == '"') {
                        inString = false;
                    }
                    continue;
                }
                if (c == '"') {
                    inString = true;
                    continue;
                }
                if (c == '{') {
                    depth++;
                    continue;
                }
                if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        if (start >= 0) {
                            if (out == null) out = new ArrayList<>(2);
                            out.add(eventBuffer.substring(start, i + 1));
                        }
                        start = -1;
                        consumed = i + 1;
                    } else if (depth < 0) {
                        eventBuffer.setLength(0);
                        return null;
                    }
                }
            }
            if (consumed > 0) {
                eventBuffer.delete(0, Math.min(consumed, eventBuffer.length()));
            }
        }
        return out;
    }

    private void notifyError(@NonNull String error) {
        LogUtil.e("CaseBleGattClient " + error);
        listener.onError(error);
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        @SuppressLint("MissingPermission")
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            if (closed) {
                return;
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                ready = false;
                listener.onDisconnected("Connection state error: " + status);
                return;
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                LogUtil.i("CaseBleGattClient connected");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    mtuRequested = gatt.requestMtu(DESIRED_MTU);
                    LogUtil.i("CaseBleGattClient requestMtu " + DESIRED_MTU + ", started=" + mtuRequested);
                    if (!mtuRequested) {
                        gatt.discoverServices();
                    }
                } else {
                    gatt.discoverServices();
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                ready = false;
                listener.onDisconnected("Disconnected");
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt gatt, int mtu, int status) {
            if (closed) {
                return;
            }
            LogUtil.i("CaseBleGattClient onMtuChanged mtu=" + mtu + ", status=" + status);
            if (status == BluetoothGatt.GATT_SUCCESS) {
                negotiatedMtu = mtu;
                gatt.discoverServices();
            } else {
                LogUtil.w("CaseBleGattClient MTU request failed, fallback to discoverServices, status=" + status);
                gatt.discoverServices();
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (closed) {
                return;
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                notifyError("discoverServices failed: " + status);
                return;
            }
            BluetoothGattService service = gatt.getService(SERVICE_UUID);
            if (service == null) {
                notifyError("OTA GATT service not found");
                return;
            }
            commandCharacteristic = service.getCharacteristic(CMD_UUID);
            eventCharacteristic = service.getCharacteristic(EVT_UUID);
            dataCharacteristic = service.getCharacteristic(DATA_UUID);
            if (commandCharacteristic == null || eventCharacteristic == null || dataCharacteristic == null) {
                notifyError("OTA GATT characteristics missing");
                return;
            }
            if (!gatt.setCharacteristicNotification(eventCharacteristic, true)) {
                notifyError("setCharacteristicNotification failed");
                return;
            }
            BluetoothGattDescriptor cccd = eventCharacteristic.getDescriptor(CCCD_UUID);
            if (cccd == null) {
                notifyError("CCCD missing");
                return;
            }
            cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            if (!gatt.writeDescriptor(cccd)) {
                notifyError("writeDescriptor failed");
            }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
            if (closed) {
                return;
            }
            if (CCCD_UUID.equals(descriptor.getUuid())) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    ready = true;
                    listener.onReady();
                } else {
                    notifyError("Descriptor write failed: " + status);
                }
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            CountDownLatch latch = writeLatch;
            writeSuccess = status == BluetoothGatt.GATT_SUCCESS;
            if (!writeSuccess) {
                notifyError("Characteristic write failed: " + status);
            }
            if (latch != null) {
                latch.countDown();
            }
        }

        @Override
        public void onCharacteristicRead(@NonNull BluetoothGatt gatt,
                                         @NonNull BluetoothGattCharacteristic characteristic,
                                         @NonNull byte[] value,
                                         int status) {
            if (!EVT_UUID.equals(characteristic.getUuid())) {
                return;
            }
            CountDownLatch latch = readLatch;
            readSuccess = status == BluetoothGatt.GATT_SUCCESS;
            if (readSuccess) {
                lastReadValue = value;
            } else {
                notifyError("Characteristic read failed: " + status);
            }
            if (latch != null) {
                latch.countDown();
            }
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            if (!EVT_UUID.equals(characteristic.getUuid())) {
                return;
            }
            CountDownLatch latch = readLatch;
            readSuccess = status == BluetoothGatt.GATT_SUCCESS;
            if (readSuccess) {
                lastReadValue = characteristic.getValue();
            } else {
                notifyError("Characteristic read failed: " + status);
            }
            if (latch != null) {
                latch.countDown();
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            handleCharacteristicChanged(characteristic, characteristic.getValue());
        }

        @Override
        public void onCharacteristicChanged(@NonNull BluetoothGatt gatt,
                                            @NonNull BluetoothGattCharacteristic characteristic,
                                            @NonNull byte[] value) {
            handleCharacteristicChanged(characteristic, value);
        }
    };

    @NonNull
    public static ParcelUuid getServiceParcelUuid() {
        return new ParcelUuid(SERVICE_UUID);
    }
}
