package com.konkril.navaraobd;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Historial de viajes para la pantalla de recorridos y gastos.
 * Un renglón por viaje en historial.csv. Como la radio se apaga con la llave, el viaje en curso
 * se guarda cada minuto en viaje_actual.csv y se pasa al historial la próxima vez que enciende.
 */
public class TripHistory {
    public static class Trip {
        public long start, end;
        public double km, gal, cost, vmax, idleMin, runMin, coolMax;
        public double kmObd, cal = 1.29;                 // km del tablero y calibración usada (para recalibrar)
        public double rawGal() { return cal > 0 ? gal / cal : gal; }
        public boolean live;
    }

    public static class Totals {
        public int trips;
        public double km, gal, cost, vmax, idleMin, runMin;
        public double kmPerGal() { return gal > 0.02 ? km / gal : 0; }
        public double avgSpeed() { return runMin > 0.5 ? km / (runMin / 60.0) : 0; }
        public double idlePct()  { return runMin > 0.5 ? idleMin * 100 / runMin : 0; }
    }

    static final String HEADER = "inicio,fin,km,galones,rd,vel_max,ralenti_min,motor_min,temp_max,km_tablero,calibracion";
    private static final SimpleDateFormat TS = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    static File histFile(Context c) { return new File(c.getFilesDir(), "navara_historial.csv"); }
    static File currentFile(Context c) { return new File(c.getFilesDir(), "viaje_actual.csv"); }

    static String line(Trip t) {
        synchronized (TS) {
            return String.format(Locale.US, "%s,%s,%.2f,%.3f,%.0f,%.0f,%.1f,%.1f,%.0f,%.2f,%.3f",
                    TS.format(new Date(t.start)), TS.format(new Date(t.end)), t.km, t.gal, t.cost,
                    t.vmax, t.idleMin, t.runMin, t.coolMax, t.kmObd, t.cal);
        }
    }

    static Trip parse(String l) {
        try {
            String[] p = l.split(",");
            Trip t = new Trip();
            synchronized (TS) {
                t.start = TS.parse(p[0]).getTime();
                t.end = TS.parse(p[1]).getTime();
            }
            t.km = Double.parseDouble(p[2]); t.gal = Double.parseDouble(p[3]); t.cost = Double.parseDouble(p[4]);
            t.vmax = Double.parseDouble(p[5]); t.idleMin = Double.parseDouble(p[6]); t.runMin = Double.parseDouble(p[7]);
            t.coolMax = Double.parseDouble(p[8]);
            t.kmObd = p.length > 9 ? Double.parseDouble(p[9]) : t.km / 1.10;
            t.cal = p.length > 10 ? Double.parseDouble(p[10]) : 1.29;
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    /** Foto del viaje en curso a partir de los datos vivos. */
    public static Trip fromLive(ObdData d, double price) { return fromLive(d, price, 1.29); }

    public static Trip fromLive(ObdData d, double price, double cal) {
        Trip t = new Trip();
        t.start = d.tripStart > 0 ? d.tripStart : System.currentTimeMillis();
        t.end = System.currentTimeMillis();
        t.km = d.tripKm;
        t.gal = d.tripGal();
        t.cost = t.gal * price;
        t.vmax = d.tripMaxSpeed;
        t.idleMin = d.tripIdleMs / 60000.0;
        t.runMin = d.tripRunMs / 60000.0;
        t.coolMax = d.tripMaxCool;
        t.kmObd = d.tripKmObd;
        t.cal = cal;
        t.live = true;
        return t;
    }

    /** Cada minuto durante el viaje. */
    public static synchronized void saveCurrent(Context c, ObdData d, double price, double cal) {
        try (FileWriter w = new FileWriter(currentFile(c))) {
            w.write(line(fromLive(d, price, cal)) + "\n");
        } catch (Exception ignored) { }
    }

    /** Al terminar el viaje (o al encender, si quedó uno sin cerrar). */
    public static synchronized void finishCurrent(Context c) {
        File cur = currentFile(c);
        if (!cur.exists()) return;
        try (BufferedReader r = new BufferedReader(new FileReader(cur))) {
            Trip t = parse(r.readLine());
            if (t != null && (t.km >= 0.05 || t.runMin >= 1)) append(c, t);
        } catch (Exception ignored) { }
        cur.delete();
    }

    static synchronized void append(Context c, Trip t) {
        File f = histFile(c);
        boolean isNew = !f.exists();
        try (FileWriter w = new FileWriter(f, true)) {
            if (isNew) w.write(HEADER + "\n");
            w.write(line(t) + "\n");
        } catch (Exception ignored) { }
    }

    public static synchronized List<Trip> load(Context c) {
        List<Trip> out = new ArrayList<>();
        File f = histFile(c);
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("inicio")) continue;
                Trip t = parse(l);
                if (t != null) out.add(t);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Inicio del periodo: 0 = hoy, 1 = esta semana (desde el lunes), 2 = este mes. */
    public static long periodStart(int period) {
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        if (period == 1) {
            int dow = k.get(Calendar.DAY_OF_WEEK);                 // domingo = 1
            int back = (dow + 5) % 7;                              // días desde el lunes
            k.add(Calendar.DAY_OF_MONTH, -back);
        } else if (period == 2) {
            k.set(Calendar.DAY_OF_MONTH, 1);
        }
        return k.getTimeInMillis();
    }

    public static Totals totals(List<Trip> trips, long from) {
        Totals s = new Totals();
        for (Trip t : trips) {
            if (t.start < from) continue;
            s.trips++;
            s.km += t.km; s.gal += t.gal; s.cost += t.cost;
            s.vmax = Math.max(s.vmax, t.vmax);
            s.idleMin += t.idleMin; s.runMin += t.runMin;
        }
        return s;
    }

    /**
     * Una sola vez: arma el historial con los registros que ya existen en la radio
     * (viajes de antes de esta versión), calculando km y galones desde el CSV.
     */
    public static void backfill(Context c, Prefs prefs) {
        if (histFile(c).exists()) return;
        double cal = prefs.lim("fuel_cal"), price = prefs.lim("fuel_price");
        List<File> files = LogWriter.list(c);
        java.util.Collections.reverse(files);                       // del más viejo al más nuevo
        for (File f : files) {
            String n = f.getName();
            if (!n.endsWith(".csv") || n.contains("_estudio")) continue;
            Trip t = fromCsv(f, cal, price);
            if (t != null && (t.km >= 0.05 || t.runMin >= 1)) append(c, t);
        }
        if (!histFile(c).exists()) {               // sin viajes viejos: se crea vacío para no repetir
            try (FileWriter w = new FileWriter(histFile(c))) { w.write(HEADER + "\n"); } catch (Exception ignored) { }
        }
    }

    static Trip fromCsv(File f, double cal, double price) {
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String head = r.readLine();
            if (head == null) return null;
            String[] h = head.split(",");
            int iTs = idx(h, "fecha_hora"), iRpm = idx(h, "rpm"), iSp = idx(h, "speed"), iLoad = idx(h, "load"), iCool = idx(h, "coolant");
            if (iTs < 0 || iRpm < 0) return null;
            Trip t = new Trip();
            long prev = 0;
            String l;
            while ((l = r.readLine()) != null) {
                String[] p = l.split(",", -1);
                if (p.length <= Math.max(iRpm, iTs)) continue;
                long ts;
                synchronized (TS) { ts = TS.parse(p[iTs]).getTime(); }
                if (t.start == 0) t.start = ts;
                t.end = ts;
                long dt = prev == 0 ? 1000 : Math.min(ts - prev, 5000);
                prev = ts;
                Double rpm = num(p, iRpm), sp = num(p, iSp), load = num(p, iLoad), cool = num(p, iCool);
                if (sp != null) {
                    t.kmObd += sp * dt / 3_600_000.0;
                    sp *= ObdData.I.speedFactor;
                    t.km += sp * dt / 3_600_000.0;
                    t.vmax = Math.max(t.vmax, sp);
                }
                if (cool != null) t.coolMax = Math.max(t.coolMax, cool);
                if (rpm != null && rpm > 400) {
                    t.runMin += dt / 60000.0;
                    if (sp == null || sp < 1) t.idleMin += dt / 60000.0;
                }
                t.gal += ObdData.estimateLh(rpm, load, cal) * dt / 3_600_000.0 / ObdData.GAL;
            }
            t.cost = t.gal * price;
            t.cal = cal;
            return t.start > 0 ? t : null;
        } catch (Exception e) {
            return null;
        }
    }

    static int idx(String[] h, String k) { for (int i = 0; i < h.length; i++) if (h[i].equals(k)) return i; return -1; }

    static Double num(String[] p, int i) {
        if (i < 0 || i >= p.length || p[i].isEmpty()) return null;
        try { return Double.parseDouble(p[i]); } catch (Exception e) { return null; }
    }
}
