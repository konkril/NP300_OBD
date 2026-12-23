package com.konkril.navaraobd;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.HashSet;
import java.util.Set;

/**
 * Sube los registros a la carpeta NavaraOBD del Google Drive a través del
 * script de Google (drive/NavaraOBD_Drive.gs). Si no hay internet, quedan en
 * cola y se reintentan al próximo arranque.
 */
public class DriveUploader {
    private static final String KEY = "pending_upload";
    private static final String DONE = "uploaded_names";
    private static volatile boolean snapBusy;

    static void markDone(Context c, File f) {
        SharedPreferences p = c.getSharedPreferences("navara_obd", Context.MODE_PRIVATE);
        Set<String> s = new HashSet<>(p.getStringSet(DONE, new HashSet<>()));
        s.add(f.getName() + "|" + f.length());
        p.edit().putStringSet(DONE, s).apply();
    }

    static boolean isDone(Context c, File f) {
        return c.getSharedPreferences("navara_obd", Context.MODE_PRIVATE)
                .getStringSet(DONE, new HashSet<>()).contains(f.getName() + "|" + f.length());
    }

    /**
     * Al encender: la radio se apaga junto con la llave y la app no alcanza a cerrar el viaje.
     * Aquí se buscan los archivos que quedaron sin subir (o que crecieron después) y se ponen en cola.
     */
    public static void recoverOrphans(Context c, File openNow) {
        for (File f : LogWriter.list(c)) {
            if (f.length() == 0 || f.equals(openNow) || isDone(c, f)) continue;
            if (System.currentTimeMillis() - f.lastModified() < 60_000) continue;
            if (f.getName().endsWith("_estudio.csv")) continue;   // ya no se suben
            enqueue(c, f);
        }
        uploadPending(c);
    }

    /** Durante el viaje: sube lo que va del registro (Google reemplaza el archivo por nombre). */
    public static void uploadSnapshot(Context ctx, File... files) {
        final Context c = ctx.getApplicationContext();
        if (snapBusy || !configured(c)) return;
        snapBusy = true;
        new Thread(() -> {
            try { for (File f : files) if (f != null && f.exists() && f.length() > 0) upload(c, f); }
            finally { snapBusy = false; }
        }, "drive-snapshot").start();
    }
    private static volatile boolean busy;

    public static String url(Context c) {
        String u = new Prefs(c).driveUrl();
        return u.isEmpty() ? BuildConfig.DRIVE_URL : u;
    }

    public static boolean configured(Context c) { return url(c).startsWith("https://"); }

    public static void enqueue(Context c, File f) {
        SharedPreferences p = c.getSharedPreferences("navara_obd", Context.MODE_PRIVATE);
        Set<String> s = new HashSet<>(p.getStringSet(KEY, new HashSet<>()));
        s.add(f.getAbsolutePath());
        p.edit().putStringSet(KEY, s).apply();
    }

    public static int pending(Context c) {
        return c.getSharedPreferences("navara_obd", Context.MODE_PRIVATE).getStringSet(KEY, new HashSet<>()).size();
    }

    /** Intenta subir todo lo pendiente en un hilo aparte. */
    public static void uploadPending(Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (busy || !configured(c)) return;
        busy = true;
        new Thread(() -> {
            try {
                SharedPreferences p = c.getSharedPreferences("navara_obd", Context.MODE_PRIVATE);
                Set<String> s = new HashSet<>(p.getStringSet(KEY, new HashSet<>()));
                for (String path : new HashSet<>(s)) {
                    File f = new File(path);
                    if (path.endsWith("_estudio.csv")) {                 // modo estudio eliminado: no se sube
                        s.remove(path);
                        p.edit().putStringSet(KEY, new HashSet<>(s)).apply();
                        continue;
                    }
                    if (!f.exists() || f.length() == 0 || upload(c, f)) {
                        if (f.exists() && f.length() > 0) markDone(c, f);
                        s.remove(path);
                        p.edit().putStringSet(KEY, new HashSet<>(s)).apply();
                    }
                }
            } finally {
                busy = false;
            }
        }, "drive-upload").start();
    }

    static boolean upload(Context c, File f) {
        HttpURLConnection con = null;
        try {
            String u = url(c);
            boolean gz = c.getSharedPreferences("navara_obd", Context.MODE_PRIVATE).getInt("script_v", 1) >= 2;
            u += (u.contains("?") ? "&" : "?") + "name=" + URLEncoder.encode(f.getName(), "UTF-8") + (gz ? "&gz=1" : "");
            con = (HttpURLConnection) new URL(u).openConnection();
            con.setInstanceFollowRedirects(false);   // Google redirige tras guardar; con eso basta
            con.setConnectTimeout(15000);
            con.setReadTimeout(30000);
            con.setDoOutput(true);
            con.setRequestMethod("POST");
            con.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            byte[] body = readAll(f);
            if (gz) body = android.util.Base64.encode(gzip(body), android.util.Base64.NO_WRAP);   // ~6 veces menos datos
            con.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = con.getOutputStream()) { out.write(body); }
            int code = con.getResponseCode();
            if (code >= 300 && code < 400) {
                // Google guarda y redirige a la respuesta del script: se lee con GET
                String loc = con.getHeaderField("Location");
                con.disconnect();
                if (loc == null) return false;
                con = (HttpURLConnection) new URL(loc).openConnection();
                con.setConnectTimeout(15000);
                con.setReadTimeout(30000);
                code = con.getResponseCode();
            }
            if (code != 200) return false;
            InputStream in = con.getInputStream();
            byte[] b = new byte[64];
            int n = in.read(b);
            String r = n > 0 ? new String(b, 0, n, "UTF-8").trim() : "";
            return r.startsWith("OK");
        } catch (Exception e) {
            return false;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    static byte[] readAll(File f) throws java.io.IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream((int) f.length());
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        }
        return bo.toByteArray();
    }

    static byte[] gzip(byte[] data) throws java.io.IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(data.length / 4 + 64);
        try (java.util.zip.GZIPOutputStream z = new java.util.zip.GZIPOutputStream(bo)) { z.write(data); }
        return bo.toByteArray();
    }
}
