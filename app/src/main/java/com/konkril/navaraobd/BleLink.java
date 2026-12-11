package com.konkril.navaraobd;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Enlace serie sobre Bluetooth LE para adaptadores ELM327 BLE (Veepeak OBDCheck BLE).
 * Veepeak usa servicio FFF0 (notify FFF1 / write FFF2); otros clones usan FFE0/FFE1.
 * Si no encuentra esos, busca cualquier característica notify + write.
 */
@SuppressWarnings({"MissingPermission", "deprecation"})
public class BleLink {
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private final Context ctx;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic rx, tx;
    private volatile boolean connected;
    private CountDownLatch connLatch, discLatch, descLatch;
    private final StringBuilder buf = new StringBuilder();
    private final LinkedBlockingQueue<String> responses = new LinkedBlockingQueue<>();

    public BleLink(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    public boolean isConnected() { return connected; }

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connected = true;
            } else {
                connected = false;
                responses.offer("\u0000DISCONNECTED");
            }
            if (connLatch != null) connLatch.countDown();
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (discLatch != null) discLatch.countDown();
        }

        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            if (descLatch != null) descLatch.countDown();
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue();
            if (v != null) onBytes(v);
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] v) {
            onBytes(v);
        }
    };

    private void onBytes(byte[] v) {
        synchronized (buf) {
            buf.append(new String(v, StandardCharsets.ISO_8859_1));
            int i;
            while ((i = buf.indexOf(">")) >= 0) {
                responses.offer(buf.substring(0, i));
                buf.delete(0, i + 1);
            }
        }
    }

    public void connect(String address) throws IOException {
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null || !ad.isEnabled()) throw new IOException("Bluetooth apagado");
        BluetoothDevice dev = ad.getRemoteDevice(address);
        close();
        connLatch = new CountDownLatch(1);
        gatt = dev.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE);
        if (gatt == null) throw new IOException("No se pudo abrir GATT");
        await(connLatch, 12000, "Veepeak no responde (¿contacto apagado o lejos?)");
        if (!connected) throw new IOException("Conexión rechazada");

        discLatch = new CountDownLatch(1);
        sleep(300);
        if (!gatt.discoverServices()) throw new IOException("Error al descubrir servicios");
        await(discLatch, 8000, "Sin servicios BLE");
        pickCharacteristics();
        if (rx == null || tx == null) throw new IOException("Este adaptador no expone canal serie BLE");

        gatt.setCharacteristicNotification(rx, true);
        BluetoothGattDescriptor d = rx.getDescriptor(CCCD);
        if (d != null) {
            boolean notify = (rx.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0;
            d.setValue(notify ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                              : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE);
            descLatch = new CountDownLatch(1);
            gatt.writeDescriptor(d);
            await(descLatch, 4000, "No se activaron notificaciones");
        }
        int wt = (tx.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        tx.setWriteType(wt);
    }

    private void pickCharacteristics() {
        rx = tx = null;
        String[][] pref = {
            {"0000fff0", "0000fff1", "0000fff2"},
            {"0000ffe0", "0000ffe1", "0000ffe1"},
            {"e7810a71", "bef8d6c9", "bef8d6c9"},
        };
        for (String[] p : pref) {
            for (BluetoothGattService s : gatt.getServices()) {
                if (!s.getUuid().toString().startsWith(p[0])) continue;
                for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                    String u = c.getUuid().toString();
                    if (rx == null && u.startsWith(p[1]) && canNotify(c)) rx = c;
                    if (tx == null && u.startsWith(p[2]) && canWrite(c)) tx = c;
                }
                if (rx != null && tx != null) return;
                rx = tx = null;
            }
        }
        // Genérico: primer servicio no estándar con notify + write
        for (BluetoothGattService s : gatt.getServices()) {
            String su = s.getUuid().toString();
            if (su.startsWith("00001800") || su.startsWith("00001801") || su.startsWith("0000180a")) continue;
            BluetoothGattCharacteristic n = null, wr = null;
            for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                if (n == null && canNotify(c)) n = c;
                if (wr == null && canWrite(c)) wr = c;
            }
            if (n != null && wr != null) { rx = n; tx = wr; return; }
        }
    }

    static boolean canNotify(BluetoothGattCharacteristic c) {
        return (c.getProperties() & (BluetoothGattCharacteristic.PROPERTY_NOTIFY
                | BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0;
    }

    static boolean canWrite(BluetoothGattCharacteristic c) {
        return (c.getProperties() & (BluetoothGattCharacteristic.PROPERTY_WRITE
                | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0;
    }

    /** Envía un comando y espera el prompt '>' del ELM. Devuelve el texto crudo. */
    public String send(String cmd, long timeoutMs) throws IOException {
        if (!connected || gatt == null) throw new IOException("Desconectado");
        responses.clear();
        synchronized (buf) { buf.setLength(0); }
        byte[] data = (cmd + "\r").getBytes(StandardCharsets.ISO_8859_1);
        for (int off = 0; off < data.length; off += 20) {
            int n = Math.min(20, data.length - off);
            byte[] chunk = new byte[n];
            System.arraycopy(data, off, chunk, 0, n);
            boolean ok = false;
            for (int t = 0; t < 5 && !ok; t++) {
                tx.setValue(chunk);
                ok = gatt.writeCharacteristic(tx);
                if (!ok) sleep(40);
            }
            if (!ok) throw new IOException("Fallo al escribir en Veepeak");
        }
        try {
            String r = responses.poll(timeoutMs, TimeUnit.MILLISECONDS);
            if (r == null) return "TIMEOUT";
            if (r.startsWith("\u0000DISCONNECTED")) throw new IOException("Veepeak se desconectó");
            return r;
        } catch (InterruptedException e) {
            throw new IOException("Interrumpido");
        }
    }

    public void close() {
        connected = false;
        if (gatt != null) {
            try { gatt.disconnect(); } catch (Exception ignored) { }
            try { gatt.close(); } catch (Exception ignored) { }
            gatt = null;
        }
        rx = tx = null;
    }

    private static void await(CountDownLatch l, long ms, String err) throws IOException {
        try {
            if (!l.await(ms, TimeUnit.MILLISECONDS)) throw new IOException(err);
        } catch (InterruptedException e) {
            throw new IOException("Interrumpido");
        }
    }

    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }
}
