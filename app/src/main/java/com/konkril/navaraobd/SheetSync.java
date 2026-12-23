package com.konkril.navaraobd;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Lee las cargas de combustible de la Frontier desde la hoja de Flota Pro RD (vía el script de Google).
 * Cada carga = tanque lleno. Con los galones reales entre dos cargas, la app recalibra su cálculo
 * de consumo; también toma el precio por galón y el odómetro anotado.
 */
public class SheetSync {
    private static volatile boolean busy;
    private static volatile long lastRun;

    public static class Fill { long t; double gal, rd, km; }

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("navara_obd", Context.MODE_PRIVATE); }

    public static long lastFillTime(Context c) { return sp(c).getLong("sheet_fill_t", 0); }
    public static String lastInfo(Context c) { return sp(c).getString("sheet_fill_info", ""); }

    /** Pide las cargas como máximo cada 20 minutos (force = siempre). */
    public static void sync(Context ctx, boolean force) {
        final Context c = ctx.getApplicationContext();
        long now = System.currentTimeMillis();
        if (busy || !DriveUploader.configured(c) || (!force && now - lastRun < 20 * 60_000)) return;
        busy = true;
        lastRun = now;
        new Thread(() -> {
            try { run(c); } catch (Exception ignored) { } finally { busy = false; }
        }, "sheet-sync").start();
    }

    static void run(Context c) throws Exception {
        List<Fill> fills = fetch(c);
        if (fills.isEmpty()) return;
        Prefs prefs = new Prefs(c);
        ObdData d = ObdData.I;
        List<TripHistory.Trip> trips = TripHistory.load(c);
        long last = lastFillTime(c);
        StringBuilder log = new StringBuilder();
        Fill newest = fills.get(fills.size() - 1);

        if (last == 0) {
            last = newest.t;                                // primera vez: la última carga es el punto de partida
            log.append("Punto de partida: carga del ").append(day(newest.t)).append('\n');
        } else {
            for (Fill f : fills) {
                if (f.t <= last) continue;
                double raw = 0, km = 0;
                for (TripHistory.Trip t : trips)
                    if (t.start >= last && t.start < f.t) { raw += t.rawGal(); km += t.km; }
                double oldCal = prefs.lim("fuel_cal"), newCal = oldCal;
                if (raw >= 2) {
                    double k = Math.max(0.7, Math.min(2.0, f.gal / raw));
                    newCal = raw >= 8 ? k : (oldCal + k) / 2;          // con poco recorrido pesa la mitad
                    prefs.setLim("fuel_cal", String.format(Locale.US, "%.3f", newCal));
                }
                appendFill(c, f, raw * oldCal, km, newCal);
                log.append(String.format(Locale.US, "Carga del %s: %.2f gal reales vs %.2f calculados en %.0f km → calibración %.2f%n",
                        day(f.t), f.gal, raw * oldCal, km, newCal));
                last = f.t;
            }
        }
        if (newest.rd > 0 && newest.gal > 0) prefs.setLim("fuel_price", String.format(Locale.US, "%.2f", newest.rd / newest.gal));

        // Desde la última carga: galones crudos, km reales y km de tablero recorridos
        double raw = 0, km = 0, kmObd = 0;
        for (TripHistory.Trip t : trips) if (t.start >= last) { raw += t.rawGal(); km += t.km; kmObd += t.kmObd; }
        if (d.tripStart >= last && d.tripStart > 0) {
            raw += d.tripGal() / Math.max(0.1, prefs.lim("fuel_cal"));
            km += d.tripKm;
        }
        d.fillRawGal = raw;
        d.fillKm = km;
        prefs.setFillProgress(raw, km);
        sp(c).edit().putLong("fill_time", last).putLong("sheet_fill_t", last).apply();
        if (newest.km > 0 && newest.t == last) {
            // odómetro = el anotado en la carga + lo recorrido después (sin el viaje en curso, que se suma aparte)
            prefs.setLim("odo", String.format(Locale.US, "%.0f", newest.km + kmObd));
        }
        String info = String.format(Locale.US, "Última carga (Flota Pro): %s · %.2f gal · RD$ %,.0f · calibración %.2f",
                day(newest.t), newest.gal, newest.rd, prefs.lim("fuel_cal"));
        sp(c).edit().putString("sheet_fill_info", info).apply();
    }

    static List<Fill> fetch(Context c) throws Exception {
        String u = DriveUploader.url(c);
        u += (u.contains("?") ? "&" : "?") + "action=llenados";
        HttpURLConnection con = (HttpURLConnection) new URL(u).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(30000);
        con.setInstanceFollowRedirects(true);
        int code = con.getResponseCode();
        if (code >= 300 && code < 400) {                     // por si no siguió la redirección de Google
            String loc = con.getHeaderField("Location");
            con.disconnect();
            con = (HttpURLConnection) new URL(loc).openConnection();
            con.setConnectTimeout(15000);
            con.setReadTimeout(30000);
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (InputStream in = con.getInputStream()) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        } finally { con.disconnect(); }
        String body = bo.toString("UTF-8").trim();
        List<Fill> out = new ArrayList<>();
        if (!body.startsWith("{")) return out;              // script viejo (sin lectura de la hoja) o clave mala
        JSONObject root = new JSONObject(body);
        sp(c).edit().putInt("script_v", root.optInt("v", 1)).apply();   // v2 = acepta archivos comprimidos
        JSONObject oil = root.optJSONObject("aceite");
        if (oil != null && oil.optDouble("proximo", 0) > 0) {
            Prefs pr = new Prefs(c);
            pr.setLim("oil_next", String.format(Locale.US, "%.0f", oil.optDouble("proximo")));
            sp(c).edit().putLong("oil_t", oil.optLong("t")).putFloat("oil_km", (float) oil.optDouble("km", 0)).apply();
        }
        JSONArray a = root.optJSONArray("llenados");
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Fill f = new Fill();
            f.t = o.optLong("t"); f.gal = o.optDouble("gal", 0); f.rd = o.optDouble("rd", 0); f.km = o.optDouble("km", 0);
            if (f.t > 0 && f.gal > 0) out.add(f);
        }
        return out;
    }

    static void appendFill(Context c, Fill f, double appGal, double km, double cal) {
        try {
            File file = new File(c.getFilesDir(), "navara_llenados.csv");
            boolean isNew = !file.exists();
            try (FileWriter w = new FileWriter(file, true)) {
                if (isNew) w.write("fecha,galones,rd,precio,odometro,km_reales,km_gal_real,galones_app,calibracion\n");
                w.write(String.format(Locale.US, "%s,%.3f,%.0f,%.2f,%.0f,%.1f,%.1f,%.3f,%.3f%n",
                        new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(f.t)), f.gal, f.rd,
                        f.gal > 0 ? f.rd / f.gal : 0, f.km, km, f.gal > 0 ? km / f.gal : 0, appGal, cal));
            }
            DriveUploader.uploadSnapshot(c, file);
        } catch (Exception ignored) { }
    }

    static String day(long t) { return new SimpleDateFormat("dd/MM", Locale.US).format(new Date(t)); }
}
