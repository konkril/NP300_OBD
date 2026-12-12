package com.konkril.navaraobd;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Registra cada viaje en CSV (1 fila por segundo) + un archivo de eventos/resumen.
 * Se guardan en la carpeta de la app y se copian a Descargas/NavaraOBD para subirlos al Drive.
 */
public class LogWriter {
    public static final String PUBLIC_DIR = Environment.DIRECTORY_DOWNLOADS + "/NavaraOBD";
    private static final String[] EXTRA = {"speed_real", "volt", "boost_bar", "fuel_lh", "trip_km", "trip_l", "trip_gal", "lat", "lon", "gps_kmh", "alt_m"};

    private final Context ctx;
    private BufferedWriter csv, ev, st;
    private File csvFile, evFile, stFile;
    private long start, lastRow;
    private final SimpleDateFormat ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
    private final SimpleDateFormat hm = new SimpleDateFormat("HH:mm:ss", Locale.US);

    // resumen del viaje
    private double maxCool = -999, maxRpm, maxSpeed, maxBoost = -9, minVoltRun = 99, maxVolt, maxIat = -999, distKm;
    private long runningMs;
    private int rows, stRows;

    public LogWriter(Context c) { ctx = c.getApplicationContext(); }

    public static File dir(Context c) {
        File d = new File(c.getExternalFilesDir(null), "logs");
        d.mkdirs();
        return d;
    }

    public boolean isOpen() { return csv != null; }

    public synchronized void open(ObdData d) {
        if (csv != null) return;
        try {
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            csvFile = new File(dir(ctx), "navara_" + stamp + ".csv");
            evFile = new File(dir(ctx), "navara_" + stamp + "_eventos.txt");
            csv = new BufferedWriter(new FileWriter(csvFile));
            ev = new BufferedWriter(new FileWriter(evFile));
            StringBuilder h = new StringBuilder("fecha_hora,seg");
            for (Pid p : Pid.ALL) h.append(',').append(p.key);
            for (String e : EXTRA) h.append(',').append(e);
            for (NPid n : NPid.ALL) h.append(',').append(n.key);
            h.append(",mil,dtc_count,ciclo_ms,alertas\n");
            csv.write(h.toString());
            start = System.currentTimeMillis();
            lastRow = 0;
            stFile = new File(dir(ctx), "navara_" + stamp + "_estudio.csv");
            st = null;          // se crea solo si el modo estudio escribe algo
            ev.write("Navara OBD · viaje " + ts.format(new Date()) + "\n");
            ev.write("Vehículo: Nissan NP300 Frontier D23 YD25DDTi 2016\n");
            ev.write("Adaptador: " + d.elmVersion + " · " + d.protocol + "\n");
            StringBuilder sp = new StringBuilder("PIDs soportados:");
            for (Pid p : Pid.ALL) if (d.supported[p.pid]) sp.append(' ').append(p.key);
            ev.write(sp + "\n\n");
            ev.flush();
        } catch (Exception e) {
            csv = null;
        }
    }

    public synchronized void row(ObdData d) {
        if (csv == null) return;
        long now = System.currentTimeMillis();
        if (now - lastRow < 1000) return;
        long dt = lastRow == 0 ? 1000 : now - lastRow;
        lastRow = now;
        try {
            StringBuilder r = new StringBuilder();
            r.append(ts.format(new Date(now))).append(',').append((now - start) / 1000);
            for (Pid p : Pid.ALL) r.append(',').append(fmt(d.get(p.key), p.decimals));
            r.append(',').append(fmt(d.speedReal(), 1));
            r.append(',').append(fmt(d.get("volt"), 2));      // ATRV del adaptador (n_volt va aparte)
            r.append(',').append(fmt(d.boostBar(), 2));
            r.append(',').append(fmt(d.fuelLh, 2));
            r.append(',').append(fmt(d.tripKm, 3));
            r.append(',').append(fmt(d.tripL, 3));
            r.append(',').append(fmt(d.tripGal(), 4));
            boolean g = d.gpsFresh();
            r.append(',').append(g ? fmt(d.lat, 6) : "");
            r.append(',').append(g ? fmt(d.lon, 6) : "");
            r.append(',').append(g ? fmt(d.gpsKmh, 1) : "");
            r.append(',').append(g ? fmt(d.alt, 0) : "");
            for (NPid n : NPid.ALL) r.append(',').append(fmt(d.get(n.key), n.decimals));
            r.append(',').append(d.mil == null ? "" : (d.mil ? "1" : "0"));
            r.append(',').append(d.dtcCount < 0 ? "" : String.valueOf(d.dtcCount));
            r.append(',').append(d.cycleMs);
            StringBuilder al = new StringBuilder();
            for (AlertEngine.Alert a : d.alerts) { if (al.length() > 0) al.append(" | "); al.append(a.text.replace(",", ".")); }
            r.append(',').append(al).append('\n');
            csv.write(r.toString());
            if (++rows % 10 == 0) csv.flush();

            Double c = d.get("coolant"), rpm = d.get("rpm"), sp = d.get("speed"), b = d.boostBar(), v = d.volts(), iat = d.get("iat");
            if (c != null) maxCool = Math.max(maxCool, c);
            if (rpm != null) maxRpm = Math.max(maxRpm, rpm);
            if (sp != null) { maxSpeed = Math.max(maxSpeed, sp); distKm += sp * dt / 3_600_000.0; }
            if (b != null) maxBoost = Math.max(maxBoost, b);
            if (iat != null) maxIat = Math.max(maxIat, iat);
            if (v != null && !v.isNaN()) {
                maxVolt = Math.max(maxVolt, v);
                if (d.engineRunning()) minVoltRun = Math.min(minVoltRun, v);
            }
            if (d.engineRunning()) runningMs += dt;
        } catch (Exception ignored) { }
    }

    /** Modo estudio: un dato crudo de Nissan con el contexto del motor en ese instante. */
    public synchronized void study(String id, String hex, ObdData d) {
        if (csv == null) return;
        try {
            if (st == null) {
                st = new BufferedWriter(new FileWriter(stFile));
                st.write("fecha_hora,id,hex,rpm,speed,coolant,iat,map,maf,rail,load,throttle,volt\n");
            }
            st.write(ts.format(new Date()) + "," + id + "," + hex + "," + fmt(d.get("rpm"), 0) + "," + fmt(d.get("speed"), 0)
                    + "," + fmt(d.get("coolant"), 0) + "," + fmt(d.get("iat"), 0) + "," + fmt(d.get("map"), 0)
                    + "," + fmt(d.get("maf"), 1) + "," + fmt(d.get("rail"), 0) + "," + fmt(d.get("load"), 0)
                    + "," + fmt(d.get("throttle"), 0) + "," + fmt(d.volts(), 2) + "\n");
            if (++stRows % 30 == 0) st.flush();
        } catch (Exception ignored) { }
    }

    public synchronized void event(String text) {
        if (ev == null) return;
        try { ev.write(hm.format(new Date()) + "  " + text + "\n"); ev.flush(); } catch (Exception ignored) { }
    }

    /** Cierra el viaje, escribe el resumen y copia los archivos a Descargas/NavaraOBD. */
    public synchronized void close() {
        if (csv == null) return;
        try {
            csv.flush(); csv.close();
            ev.write("\n--- RESUMEN ---\n");
            ev.write(String.format(Locale.US, "Duración registro: %d min · motor encendido: %d min%n",
                    (System.currentTimeMillis() - start) / 60000, runningMs / 60000));
            ev.write(String.format(Locale.US, "Distancia aprox.: %.1f km · Vel. máx: %.0f km/h · RPM máx: %.0f%n", distKm, maxSpeed, maxRpm));
            if (maxCool > -999) ev.write(String.format(Locale.US, "Refrigerante máx: %.0f °C%n", maxCool));
            if (maxIat > -999) ev.write(String.format(Locale.US, "Aire admisión máx: %.0f °C%n", maxIat));
            if (maxBoost > -9) ev.write(String.format(Locale.US, "Turbo máx: %.2f bar%n", maxBoost));
            if (maxVolt > 0) ev.write(String.format(Locale.US, "Voltaje máx: %.2f V · mín con motor: %s%n", maxVolt,
                    minVoltRun < 99 ? String.format(Locale.US, "%.2f V", minVoltRun) : "--"));
            ObdData od = ObdData.I;
            if (od.tripL > 0.01) {
                ev.write(String.format(Locale.US, "Consumo estimado: %.2f galones · %.1f km/gal%n",
                        od.tripGal(), od.tripKmPerGal()));
                double price = new Prefs(ctx).lim("fuel_price");
                if (price > 0) ev.write(String.format(Locale.US, "Costo aprox.: RD$ %.0f%n", od.tripL / ObdData.GAL * price));
            }
            ev.write("Filas: " + rows + "\n");
            ev.flush(); ev.close();
        } catch (Exception ignored) { }
        File s = null;
        if (st != null) { try { st.flush(); st.close(); } catch (Exception ignored) { } s = stFile; }
        csv = null; ev = null; st = null;
        if (s != null && rows >= 5) { exportPublic(ctx, s); DriveUploader.enqueue(ctx, s); }
        File c = csvFile, e = evFile;
        if (rows < 5) { c.delete(); e.delete(); }   // viajes vacíos no se guardan
        else {
            exportPublic(ctx, c); exportPublic(ctx, e);
            DriveUploader.enqueue(ctx, c); DriveUploader.enqueue(ctx, e);
        }
        rows = 0; runningMs = 0; distKm = 0; maxCool = -999; maxRpm = 0; maxSpeed = 0; maxBoost = -9; minVoltRun = 99; maxVolt = 0; maxIat = -999;
    }

    /** Escribe a disco todo lo pendiente y devuelve los archivos del viaje abierto. */
    public synchronized File[] flushAll() {
        try { if (csv != null) csv.flush(); if (ev != null) ev.flush(); if (st != null) st.flush(); } catch (Exception ignored) { }
        if (csv == null) return new File[0];
        return st != null ? new File[]{csvFile, evFile, stFile} : new File[]{csvFile, evFile};
    }

    public synchronized File currentCsv() { return csv != null ? csvFile : null; }

    /** Borra de la radio los registros de más de 30 días que ya están en el Drive (y su copia en Descargas). */
    @SuppressWarnings("deprecation")
    public static void cleanup(Context c) {
        long limit = System.currentTimeMillis() - 30L * 86_400_000L;
        for (File f : list(c)) {
            if (f.lastModified() > limit || !DriveUploader.isDone(c, f)) continue;
            String name = f.getName();
            f.delete();
            try {
                ContentResolver cr = c.getContentResolver();
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    cr.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                            new String[]{name, PUBLIC_DIR + "%"});
                } else {
                    File pub = new File(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "NavaraOBD"), name);
                    cr.delete(MediaStore.Files.getContentUri("external"), MediaStore.MediaColumns.DATA + "=?",
                            new String[]{pub.getAbsolutePath()});
                    pub.delete();
                }
            } catch (Exception ignored) { }
        }
    }

    public static List<File> list(Context c) {
        File[] fs = dir(c).listFiles();
        List<File> out = new ArrayList<>();
        if (fs == null) return out;
        Arrays.sort(fs, (a, b) -> b.getName().compareTo(a.getName()));
        out.addAll(Arrays.asList(fs));
        return out;
    }

    /** Copia un archivo a Descargas/NavaraOBD. Devuelve un Uri content:// para compartir. */
    public static Uri exportPublic(Context c, File f) {
        return android.os.Build.VERSION.SDK_INT >= 29 ? exportQ(c, f) : exportLegacy(c, f);
    }

    /** Android 9 y anteriores: copia directa a Descargas y registro en MediaStore (pide permiso de almacenamiento). */
    @SuppressWarnings("deprecation")
    static Uri exportLegacy(Context c, File f) {
        try {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "NavaraOBD");
            dir.mkdirs();
            File dst = new File(dir, f.getName());
            try (InputStream in = new FileInputStream(f); OutputStream out = new java.io.FileOutputStream(dst)) {
                byte[] b = new byte[16384];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
            }
            ContentResolver cr = c.getContentResolver();
            Uri files = MediaStore.Files.getContentUri("external");
            try (android.database.Cursor cur = cr.query(files, new String[]{MediaStore.MediaColumns._ID},
                    MediaStore.MediaColumns.DATA + "=?", new String[]{dst.getAbsolutePath()}, null)) {
                if (cur != null && cur.moveToFirst()) return Uri.withAppendedPath(files, String.valueOf(cur.getLong(0)));
            } catch (Exception ignored) { }
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DATA, dst.getAbsolutePath());
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, f.getName());
            cv.put(MediaStore.MediaColumns.TITLE, f.getName());
            cv.put(MediaStore.MediaColumns.MIME_TYPE, f.getName().endsWith(".csv") ? "text/csv" : "text/plain");
            cv.put(MediaStore.MediaColumns.SIZE, dst.length());
            return cr.insert(files, cv);
        } catch (Exception e) {
            return null;
        }
    }

    /** Android 10+: MediaStore Downloads, sin permisos. */
    static Uri exportQ(Context c, File f) {
        ContentResolver cr = c.getContentResolver();
        String mime = f.getName().endsWith(".csv") ? "text/csv" : "text/plain";
        Uri uri = null;
        // ¿ya existe? se sobrescribe
        try (android.database.Cursor cur = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                new String[]{f.getName(), PUBLIC_DIR + "%"}, null)) {
            if (cur != null && cur.moveToFirst())
                uri = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(cur.getLong(0)));
        } catch (Exception ignored) { }
        try {
            if (uri == null) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, f.getName());
                cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, PUBLIC_DIR);
                uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            }
            if (uri == null) return null;
            try (InputStream in = new FileInputStream(f); OutputStream out = cr.openOutputStream(uri, "wt")) {
                byte[] b = new byte[16384];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
            }
            return uri;
        } catch (Exception e) {
            return null;
        }
    }

    static String fmt(double v, int dec) { return fmt(Double.valueOf(v), dec); }

    static String fmt(Double v, int dec) {
        if (v == null || v.isNaN()) return "";
        return String.format(Locale.US, "%." + dec + "f", v);
    }
}
