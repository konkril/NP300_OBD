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

    // ---- GPS ----
    public volatile double lat, lon, alt;
    public volatile Double gpsKmh;
    public volatile long gpsTime;
    public boolean gpsFresh() { return System.currentTimeMillis() - gpsTime < 5000; }

    // ---- consumo y viaje ----
    public volatile double fuelLh;       // litros/hora estimados ahora
    public volatile double tripKm, tripL;
    public volatile long tripStart;
    public static final double GAL = 3.78541;

    public volatile double tripMaxSpeed, tripMaxCool;
    public volatile double tripKmObd;                 // km según la computadora (lo que cuenta el odómetro del tablero)
    public volatile double speedFactor = 1.10;        // velocidad real (GPS) / velocidad de la computadora
    public volatile double fillRawGal, fillKm;        // desde el último llenado del tanque

    /** Velocidad real corregida con el GPS (las gomas 265/70R17 hacen que la computadora marque menos). */
    public Double speedReal() {
        Double s = v.get("speed");
        return s == null ? null : s * speedFactor;
    }
    public volatile long tripIdleMs, tripRunMs;

    public void resetTrip() {
        tripKm = 0; tripKmObd = 0; tripL = 0; fuelLh = 0; tripStart = System.currentTimeMillis();
        tripMaxSpeed = 0; tripMaxCool = 0; tripIdleMs = 0; tripRunMs = 0;
    }

    /**
     * La ECU de la YD25 no da el consumo (PID 5E), así que se estima con carga y RPM:
     * cantidad inyectada ~ carga, multiplicada por las vueltas. Calibrado para ~30 L/h a plena
     * carga a 4000 rpm y ~0.8 L/h en ralentí. El factor se ajusta comparando con tanques reales.
     */
    public static double estimateLh(Double rpm, Double load, double cal) {
        if (rpm == null || load == null || rpm < 300) return 0;
        return cal * rpm / 1000.0 * (0.55 + 7.0 * load / 100.0);
    }

    public double tripKmPerGal() { return tripL > 0.05 ? tripKm / (tripL / GAL) : 0; }
    public double tripL100()     { return tripKm > 0.3 ? tripL * 100 / tripKm : 0; }
    public double tripGal()      { return tripL / GAL; }
    public double galPerHour()   { return fuelLh / GAL; }

    public Double get(String k) { return v.get(k); }

    /** Voltaje preferido: ATRV del adaptador, si no el de la ECU. */
    /** El adaptador lee unos 0.65 V menos que la computadora (caída en el cable del OBD). Se ajusta solo. */
    public volatile double atrvOffset = 0.65;

    public Double volts() {
        Double n = v.get("n_volt");                 // el de la computadora es el real
        Double a = v.get("volt");
        if (n != null) {
            if (a != null && n > 11 && a > 10) atrvOffset = atrvOffset * 0.95 + (n - a) * 0.05;
            return n;
        }
        if (a != null) return a + atrvOffset;
        return v.get("ecuvolt");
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
