package com.konkril.navaraobd;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** Estado en vivo compartido entre el servicio, la pantalla y el widget. */
public class ObdData {
    public static final ObdData I = new ObdData();

    public final ConcurrentHashMap<String, Double> v = new ConcurrentHashMap<>();
    public final boolean[] supported = new boolean[0x100];

    public volatile boolean linkUp;      // BLE conectado al Veepeak
    public volatile boolean ecuUp;       // la ECU responde (contacto ON)
    public volatile String status = "Iniciando…";
    public volatile String protocol = "";
    public volatile String elmVersion = "";
    public volatile Boolean mil;         // check engine
    public volatile int dtcCount = -1;
    public volatile List<AlertEngine.Alert> alerts = new ArrayList<>();
    public volatile List<String> lastDtcs = new ArrayList<>();
    public volatile long cycleMs;

    public Double get(String k) { return v.get(k); }

    /** Voltaje preferido: ATRV del adaptador, si no el de la ECU. */
    public Double volts() {
        Double a = v.get("volt");
        return a != null ? a : v.get("ecuvolt");
    }

    /** Presión de turbo relativa en bar (MAP - atmosférica). */
    public Double boostBar() {
        Double map = v.get("map");
        if (map == null) return null;
        Double baro = v.get("baro");
        return (map - (baro != null ? baro : 101.3)) / 100.0;
    }

    public boolean engineRunning() {
        Double r = v.get("rpm");
        return r != null && r > 400;
    }

    public void clearLive() {
        v.clear();
        mil = null;
        dtcCount = -1;
        for (int i = 0; i < supported.length; i++) supported[i] = false;
    }
}
