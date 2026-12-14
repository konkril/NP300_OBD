package com.konkril.navaraobd;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;

/** Servicio en primer plano: mantiene la conexión con el Veepeak, lee la ECU, alerta y registra. */
public class ObdService extends Service {
    public interface Listener {
        void onUpdate();
        void onDtc(List<String> stored, List<String> pending, String msg);
        default void onInfo(String title, String msg) { }
        default void onModules(List<ModuleScan.Module> mods, String msg) { }
        default void onProgress(String msg) { }
    }

    public static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private static final LinkedBlockingQueue<String> commands = new LinkedBlockingQueue<>();
    private static volatile ObdService instance;

    static final String CH_SVC = "servicio", CH_ALERT = "alertas", ACTION_STOP = "com.konkril.navaraobd.STOP";

    private final ObdData d = ObdData.I;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private BleLink link;
    private Elm327 elm;
    private LogWriter log;
    private final AlertEngine alertEngine = new AlertEngine();
    private Thread worker;
    private volatile boolean alive, forceReconnect;

    private final List<Pid> fast = new ArrayList<>(), slow = new ArrayList<>();
    private final int[] misses = new int[0x100];
    private final boolean[] everOk = new boolean[0x100];
    private int cycle, slowIdx, rpmMiss, studyIdx, nIdx;
    private boolean engineRan, waitStart;          // motor apagado con la llave en ON: viaje cerrado y subido
    private long engineOffSince;
    private final java.util.Map<String, Integer> nMiss = new java.util.HashMap<>();
    private long lastWidget, lastNotif, lastFuelT;
    private LocationManager locMgr;
    private LocationListener locListener;

    // ---------- API estática para la pantalla ----------
    public static void start(Context c) {
        try { c.startForegroundService(new Intent(c, ObdService.class)); } catch (Exception ignored) { }
    }

    public static void stop(Context c) {
        c.startService(new Intent(c, ObdService.class).setAction(ACTION_STOP));
    }

    public static void reconnect(Context c) {
        ObdService s = instance;
        if (s != null) s.forceReconnect = true; else start(c);
    }

    public static boolean isRunning() { return instance != null; }

    /** "READ_DTC" o "CLEAR_DTC" */
    public static void request(String cmd) { commands.offer(cmd); }

    // ---------- ciclo de vida ----------
    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = new Prefs(this);
        link = new BleLink(this);
        elm = new Elm327(link);
        log = new LogWriter(this);
        createChannels();
        Notification n = buildNotif("Iniciando…");
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29)
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else
                startForeground(1, n);
        } catch (Exception e) {
            try { startForeground(1, n); } catch (Exception ignored) { }
        }
        startGps();
        d.speedFactor = prefs.speedFactor();
        d.fillRawGal = prefs.fillRawGal();
        d.fillKm = prefs.fillKm();
        alive = true;
        worker = new Thread(this::loop, "obd-worker");
        worker.start();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            alive = false;
            if (worker != null) worker.interrupt();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        stopGps();
        alive = false;
        if (worker != null) worker.interrupt();
        instance = null;
        d.linkUp = false; d.ecuUp = false;
        d.status = "Servicio detenido";
        publish(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    // ---------- bucle principal ----------
    private long lastSnap, lastHist;

    private void loop() {
        try {
            TripHistory.finishCurrent(this);              // viaje que quedó abierto al quitar la llave
            TripHistory.backfill(this, prefs);            // una sola vez: viajes viejos
            DriveUploader.uploadSnapshot(this, TripHistory.histFile(this));   // historial al día en el Drive
            DriveUploader.recoverOrphans(this, null);
            LogWriter.cleanup(this);                      // archivos de más de 30 días ya subidos
            SheetSync.sync(this, true);                   // cargas de combustible anotadas en Flota Pro
        } catch (Exception ignored) { }
        while (alive) {
            String addr = prefs.deviceAddr();
            if (addr.isEmpty()) {
                status("Toca VEEPEAK para elegir tu escáner");
                BleLink.sleep(2000);
                continue;
            }
            try {
                if (!link.isConnected() || forceReconnect) {
                    forceReconnect = false;
                    goOffline(null);
                    link.close();
                    String name = prefs.deviceName().isEmpty() ? addr : prefs.deviceName();
                    status("Conectando a " + name + "…");
                    link.connect(addr);
                    d.linkUp = true;
                    status("Iniciando ELM327…");
                    elm.init();
                    d.elmVersion = elm.version;
                }
                if (!d.ecuUp) {
                    readVolts();
                    handleCommands();
                    status("Veepeak conectado · esperando contacto en ON");
                    if (elm.probeEcu()) {
                        if (waitStart && !engineRunning()) {      // llave en ON pero motor apagado
                            status("Motor apagado · registro guardado y subido al Drive");
                            evaluate(); publish(false); sleepI(2000);
                            continue;
                        }
                        waitStart = false;
                        onEcuUp();
                    }
                    else { evaluate(); publish(false); sleepI(3000); }
                    continue;
                }
                pollCycle();
            } catch (IOException e) {
                link.close();
                goOffline("Sin conexión");
                status("Sin conexión: " + e.getMessage() + " · reintentando");
                sleepI(6000);
            } catch (Exception e) {
                status("Error: " + e);
                sleepI(3000);
            }
        }
        link.close();
        closeTrip();
    }

    private void onEcuUp() throws IOException {
        boolean[] s = elm.supported();
        System.arraycopy(s, 0, d.supported, 0, s.length);
        d.protocol = elm.protocol;
        d.ecuUp = true;
        rpmMiss = 0; cycle = 0; slowIdx = 0; lastSnap = 0;
        engineRan = false; engineOffSince = 0;
        d.resetTrip();
        lastFuelT = 0;
        fast.clear(); slow.clear();
        for (int i = 0; i < misses.length; i++) { misses[i] = 0; everOk[i] = false; }
        for (Pid p : Pid.ALL) {
            if (!d.supported[p.pid]) continue;
            if (p.fast) fast.add(p); else slow.add(p);
        }
        // Lectura inicial completa de los lentos
        for (Pid p : new ArrayList<>(slow)) readPid(p);
        readMil();
        elm.raw("ATSH7E0", 1000);   // directo a la ECU del motor (es la única que responde)
        nIdx = 0; nMiss.clear();
        DriveUploader.uploadPending(this);      // por si quedó algo sin subir
        if (prefs.logging()) {
            log.open(d);
            log.event("ECU en línea · " + d.protocol + " · " + fast.size() + " rápidos / " + slow.size() + " lentos");
        }
        if (Boolean.TRUE.equals(d.mil)) autoReadDtcs("Check engine encendido al arrancar");
        status("En línea · " + d.protocol);
    }

    private void pollCycle() throws IOException {
        long t0 = System.currentTimeMillis();
        handleCommands();
        for (Pid p : new ArrayList<>(fast)) readPid(p);
        if (!slow.isEmpty()) readPid(slow.get(slowIdx++ % slow.size()));
        if (cycle % 4 == 0) readVolts();
        readNissan();
        studyStep();
        if (cycle % 30 == 29) readMil();
        cycle++;

        if (d.supported[0x0C]) {
            if (d.get("rpm") == null) rpmMiss++; else rpmMiss = 0;
            if (rpmMiss >= 6) {      // ECU dejó de responder: contacto apagado
                log.event("ECU sin respuesta (contacto apagado)");
                goOffline("Contacto apagado");
                return;
            }
            Double rpm = d.get("rpm");
            if (rpm != null && rpm > 400) { engineRan = true; engineOffSince = 0; }
            else if (engineRan && rpm != null && rpm < 200) {
                long nowE = System.currentTimeMillis();
                if (engineOffSince == 0) engineOffSince = nowE;
                else if (nowE - engineOffSince > 8000) {   // motor apagado y la llave sigue en ON
                    log.event("Motor apagado con la llave en ON: se cierra el viaje y se sube al Drive");
                    waitStart = true;
                    goOffline("Motor apagado");
                    return;
                }
            }
        }
        d.cycleMs = System.currentTimeMillis() - t0;
        accumulateTrip();
        evaluate();
        log.row(d);
        long nowS = System.currentTimeMillis();
        if (lastSnap == 0) lastSnap = nowS;
        if (nowS - lastHist > 60_000) {               // cada minuto: el viaje en curso, por si se corta la luz
            lastHist = nowS;
            TripHistory.saveCurrent(this, d, prefs.lim("fuel_price"), prefs.lim("fuel_cal"));
            prefs.setFillProgress(d.fillRawGal, d.fillKm);
            prefs.setSpeedFactor(d.speedFactor);
            SheetSync.sync(this, false);
        }
        if (nowS - lastSnap > 5 * 60_000) {          // cada 5 min: copia parcial al Drive
            lastSnap = nowS;
            DriveUploader.uploadSnapshot(this, log.flushAll());
        }
        publish(false);
    }

    private void accumulateTrip() {
        long now = System.currentTimeMillis();
        double raw = ObdData.estimateLh(d.get("rpm"), d.get("load"), 1.0);
        double lh = raw * prefs.lim("fuel_cal");
        d.fuelLh = lh;
        d.v.put("fuel_lh", lh);
        calibrateSpeed();
        if (lastFuelT > 0) {
            long dt = Math.min(now - lastFuelT, 5000);
            d.tripL += lh * dt / 3_600_000.0;
            d.fillRawGal += raw * dt / 3_600_000.0 / ObdData.GAL;
            Double spObd = d.get("speed"), sp = d.speedReal();
            if (sp != null) {
                d.tripKm += sp * dt / 3_600_000.0;
                d.tripKmObd += spObd * dt / 3_600_000.0;
                d.fillKm += sp * dt / 3_600_000.0;
                d.tripMaxSpeed = Math.max(d.tripMaxSpeed, sp);
            }
            Double cool = d.get("coolant");
            if (cool != null) d.tripMaxCool = Math.max(d.tripMaxCool, cool);
            if (d.engineRunning()) {
                d.tripRunMs += dt;
                if (sp == null || sp < 1) d.tripIdleMs += dt;
            }
        }
        lastFuelT = now;
    }

    /** Un dato de Nissan por ciclo en rotación; el voltaje real, cada 3 ciclos. */
    private void readNissan() throws IOException {
        String id = cycle % 3 == 0 ? "1105" : NPid.ALL[nIdx++ % NPid.ALL.length].id;
        if (nMiss.getOrDefault(id, 0) >= 5) return;            // esta ECU no lo da
        int[] r = elm.query22(id);
        boolean ok = false;
        for (NPid n : NPid.ALL) {
            if (!n.id.equals(id)) continue;
            if (r == null || r.length < n.bytes) { d.v.remove(n.key); continue; }
            try { d.v.put(n.key, n.f.calc(r)); ok = true; } catch (Exception ignored) { }
        }
        nMiss.put(id, ok ? 0 : nMiss.getOrDefault(id, 0) + 1);
    }

    /** Modo estudio: 3 datos de Nissan por ciclo, en rotación, guardados con el contexto del motor. */
    private void studyStep() throws IOException {
        if (!prefs.study() || !log.isOpen()) return;
        java.util.List<String> ids = prefs.studyIds();
        if (ids.isEmpty()) return;
        for (int k = 0; k < 3; k++) {
            String id = ids.get(studyIdx++ % ids.size());
            String want = "62" + id;
            for (String l : elm.raw("22" + id, 600)) {
                String x = l.replace(" ", "");
                int i = x.indexOf(want);
                if (i >= 0) { log.study(id, x.substring(i + 6), d); break; }
            }
        }
    }

    /** En carretera, compara la velocidad de la computadora con la del GPS y ajusta el factor poco a poco. */
    private void calibrateSpeed() {
        Double sp = d.get("speed"), g = d.gpsKmh;
        if (sp == null || g == null || !d.gpsFresh() || sp < 40 || g < 40) return;
        double ratio = g / sp;
        if (ratio < 0.85 || ratio > 1.3) return;                // lectura rara (túnel, curva cerrada)
        d.speedFactor = d.speedFactor * 0.995 + ratio * 0.005;
    }

    /** ¿El motor está girando? (para volver a abrir viaje después de apagarlo con la llave en ON) */
    private boolean engineRunning() throws IOException {
        int[] r = elm.query(0x0C);
        return r != null && r.length >= 2 && (r[0] * 256 + r[1]) / 4.0 > 400;
    }

    private void readPid(Pid p) throws IOException {
        int[] r = elm.query(p.pid);
        if (r == null || r.length < p.bytes) {
            misses[p.pid]++;
            if (misses[p.pid] >= 3) d.v.remove(p.key);
            if (!everOk[p.pid] && misses[p.pid] >= 5) { fast.remove(p); slow.remove(p); }   // declarado pero no responde
            return;
        }
        misses[p.pid] = 0;
        everOk[p.pid] = true;
        try { d.v.put(p.key, p.f.calc(r)); } catch (Exception ignored) { }
    }

    private void readVolts() throws IOException {
        double v = elm.batteryVolts();
        if (!Double.isNaN(v) && v > 3 && v < 30) d.v.put("volt", v);
    }

    private void readMil() throws IOException {
        int[] r = elm.query(0x01);
        if (r == null || r.length < 1) return;
        boolean mil = (r[0] & 0x80) != 0;
        int count = r[0] & 0x7F;
        boolean was = Boolean.TRUE.equals(d.mil);
        d.mil = mil;
        d.dtcCount = count;
        if (mil && !was && cycle > 0) autoReadDtcs("¡Se encendió el check engine!");
    }

    private void autoReadDtcs(String why) throws IOException {
        List<String> st = elm.readDtcs("03");
        List<String> pe = elm.readDtcs("07");
        d.lastDtcs = st;
        log.event(why);
        for (String c : st) log.event("  DTC guardado " + c + " · " + DtcDb.describe(c));
        for (String c : pe) log.event("  DTC pendiente " + c + " · " + DtcDb.describe(c));
    }

    private void handleCommands() throws IOException {
        String cmd;
        while ((cmd = commands.poll()) != null) {
            if (!d.ecuUp) {
                if (cmd.equals("MODULES")) main.post(() -> { for (Listener l : listeners) l.onModules(new ArrayList<>(), "Pon el contacto en ON para leer los módulos."); });
                else postDtc(null, null, "Pon el contacto en ON (o arranca) para leer la computadora.");
                continue;
            }
            if (cmd.equals("READ_DTC")) {
                List<String> st = elm.readDtcs("03");
                List<String> pe = elm.readDtcs("07");
                d.lastDtcs = st;
                log.event("Lectura manual de códigos: " + st.size() + " guardados, " + pe.size() + " pendientes");
                for (String c : st) log.event("  DTC guardado " + c + " · " + DtcDb.describe(c));
                for (String c : pe) log.event("  DTC pendiente " + c + " · " + DtcDb.describe(c));
                postDtc(st, pe, null);
            } else if (cmd.equals("EXPLORE")) {
                explore();
            } else if (cmd.equals("MODULES")) {
                scanModules();
            } else if (cmd.equals("CLEAR_DTC")) {
                boolean ok = elm.clearDtcs();
                log.event(ok ? "Códigos BORRADOS por el usuario" : "Borrado de códigos rechazado por la ECU");
                BleLink.sleep(800);
                readMil();
                List<String> st = elm.readDtcs("03");
                List<String> pe = elm.readDtcs("07");
                d.lastDtcs = st;
                postDtc(st, pe, ok ? "Códigos borrados. Si la falla sigue, volverán a aparecer."
                                   : "La ECU no aceptó el borrado (prueba con motor apagado y contacto en ON).");
            }
        }
    }

    // ---------- explorador de sensores (estilo Car Scanner) ----------
    /**
     * Pregunta a la ECU todo lo que se puede leer sin riesgo (solo servicios de lectura):
     * quién responde en el bus, datos del modo 09 (VIN, calibración), y los identificadores
     * propios de Nissan en los servicios 21 y 22. Lo guarda en un archivo para analizarlo.
     */
    private void explore() throws IOException {
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(new java.util.Date());
        File f = new File(LogWriter.dir(this), "navara_" + stamp + "_exploracion.txt");
        int found21 = 0, found22 = 0;
        java.util.List<String> studyIds = new java.util.ArrayList<>();
        try (BufferedWriter w = new BufferedWriter(new FileWriter(f))) {
            w.write("Navara OBD · exploración " + stamp + "\nAdaptador: " + d.elmVersion + " · " + d.protocol + "\n");
            w.write("RPM al explorar: " + d.get("rpm") + " · velocidad: " + d.get("speed") + "\n\n");
            status("Explorando: módulos que responden…");
            elm.raw("ATH1", 1000);
            w.write("== Módulos que responden a 0100 (encabezado + datos) ==\n");
            for (String l : elm.raw("0100", 3000)) w.write("  " + l + "\n");
            w.write("== 0900 / 0902 VIN / 0904 calibración / 0906 CVN / 090A nombre ECU ==\n");
            for (String c : new String[]{"0900", "0902", "0904", "0906", "090A"})
                for (String l : elm.raw(c, 3000)) w.write("  " + c + " → " + l + "\n");
            elm.raw("ATH0", 1000);
            elm.raw("ATSH7E0", 1000);          // hablar directo con la ECU del motor
            w.write("\n== Servicio 21 (Nissan, identificadores locales 00-FF) ==\n");
            for (int i = 0; i <= 0xFF && alive; i++) {
                if (i % 16 == 0) status("Explorando servicio 21: " + (i * 100 / 256) + "%");
                String cmd = String.format(java.util.Locale.US, "21%02X", i);
                List<String> r = elm.raw(cmd, 800);
                String joined = String.join(" ", r).replace(" ", "");
                if (joined.contains("61" + cmd.substring(2)) || joined.matches(".*[0-9A-F]:.*")) {
                    found21++;
                    w.write("  " + cmd + " → " + String.join(" | ", r) + "\n");
                }
            }
            w.write("\n== Servicio 22 (identificadores 1100-12FF y F180-F1A0) ==\n");
            int[][] ranges = {{0x1100, 0x12FF}, {0xF180, 0xF1A0}};
            int total = 0x200 + 0x21, n = 0;
            for (int[] rg : ranges) {
                for (int id = rg[0]; id <= rg[1] && alive; id++, n++) {
                    if (n % 32 == 0) status("Explorando servicio 22: " + (n * 100 / total) + "%");
                    String cmd = String.format(java.util.Locale.US, "22%04X", id);
                    List<String> r = elm.raw(cmd, 800);
                    String joined = String.join(" ", r).replace(" ", "");
                    if (joined.contains("62" + cmd.substring(2)) || joined.matches(".*[0-9A-F]:.*")) {
                        found22++;
                        int idx = joined.indexOf("62" + cmd.substring(2));
                        String data = idx >= 0 ? joined.substring(idx + 6) : "";
                        boolean bitmap = (id & 0x1F) == 0 && data.length() == 8;   // tablas de "soportados"
                        if (idx >= 0 && !bitmap && data.length() >= 2 && data.length() <= 8) studyIds.add(cmd.substring(2));
                        w.write("  " + cmd + " → " + String.join(" | ", r) + "\n");
                    }
                }
            }
            w.write("\nEncontrados: servicio 21 = " + found21 + " · servicio 22 = " + found22 + "\n");
        } finally {
            try {
                elm.raw("ATH0", 1000);
                elm.raw("ATSH7E0", 1000);
            } catch (IOException ignored) { }
        }
        if (!studyIds.isEmpty()) {
            prefs.setStudyIds(studyIds);
            prefs.setBool("study", true);      // se activa solo; se apaga en AJUSTES
            studyIdx = 0;
        }
        LogWriter.exportPublic(this, f);
        DriveUploader.enqueue(this, f);
        DriveUploader.uploadPending(this);
        log.event("Exploración de sensores: " + found21 + " (serv. 21) + " + found22 + " (serv. 22) → " + f.getName());
        status("En línea · " + d.protocol);
        final String msg = "Respuestas propias de Nissan encontradas:\n  servicio 21: " + found21 + "\n  servicio 22: " + found22
                + "\n\nArchivo: " + f.getName() + "\nSe sube al Drive (y queda en Descargas/NavaraOBD) para analizarlo y "
                + "convertir esos datos en indicadores.";
        main.post(() -> { for (Listener l : listeners) l.onInfo("Exploración terminada", msg); });
    }

    // ---------- otros módulos (bolsa de aire, tablero, ABS...) ----------
    private void scanModules() throws IOException {
        StringBuilder log = new StringBuilder();
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(new java.util.Date());
        log.append("Navara OBD · otros módulos ").append(stamp).append('\n');
        List<ModuleScan.Module> mods;
        try {
            mods = ModuleScan.scan(elm, pct -> {
                status("Buscando módulos: " + pct + "%");
                main.post(() -> { for (Listener l : listeners) l.onProgress("Buscando módulos… " + pct + "%"); });
            }, log);
        } finally {
            status("En línea · " + d.protocol);
        }
        log.append("\nMódulos encontrados: ").append(mods.size()).append('\n');
        for (ModuleScan.Module m : mods)
            for (ModuleScan.Dtc t : m.dtcs) {
                log.append("  ").append(m.name).append(": ").append(t.code).append(" (").append(t.state).append(")\n");
                this.log.event("Código en " + m.name + ": " + t.code + " (" + t.state + ")");
            }
        File f = new File(LogWriter.dir(this), "navara_" + stamp + "_modulos.txt");
        try (BufferedWriter w = new BufferedWriter(new FileWriter(f))) { w.write(log.toString()); }
        LogWriter.exportPublic(this, f);
        DriveUploader.enqueue(this, f);
        DriveUploader.uploadPending(this);
        final String msg = mods.isEmpty() ? "Ningún otro módulo contestó. Puede que esta camioneta no los deje leer con este adaptador."
                : null;
        main.post(() -> { for (Listener l : listeners) l.onModules(mods, msg); });
    }

    // ---------- GPS ----------
    private void startGps() {
        try {
            locMgr = getSystemService(LocationManager.class);
            // Clase anónima (no lambda): en Android 9 LocationListener tiene 4 métodos obligatorios
            locListener = new LocationListener() {
                @Override public void onLocationChanged(Location l) {
                    d.lat = l.getLatitude();
                    d.lon = l.getLongitude();
                    d.alt = l.getAltitude();
                    d.gpsKmh = l.hasSpeed() ? l.getSpeed() * 3.6 : null;
                    d.gpsTime = System.currentTimeMillis();
                }
                @Override public void onStatusChanged(String p, int s, Bundle b) { }
                @Override public void onProviderEnabled(String p) { }
                @Override public void onProviderDisabled(String p) { }
            };
            locMgr.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, locListener, Looper.getMainLooper());
        } catch (Exception e) {
            locListener = null;      // sin permiso o sin GPS: se sigue sin él
        }
    }

    private void stopGps() {
        try { if (locMgr != null && locListener != null) locMgr.removeUpdates(locListener); } catch (Exception ignored) { }
    }

    private void goOffline(String why) {
        if (d.ecuUp && why != null) log.event(why);
        d.ecuUp = false;
        Double volt = d.v.get("volt");
        d.clearLive();
        if (volt != null && link.isConnected()) d.v.put("volt", volt);
        d.linkUp = link.isConnected();
        d.alerts = new ArrayList<>();
        closeTrip();
        publish(true);
    }

    private void closeTrip() {
        if (d.tripStart > 0 && (d.tripKm >= 0.05 || d.tripRunMs >= 60_000)) {
            TripHistory.saveCurrent(this, d, prefs.lim("fuel_price"), prefs.lim("fuel_cal"));
            TripHistory.finishCurrent(this);
            File h = TripHistory.histFile(this);
            DriveUploader.uploadSnapshot(this, h);      // historial al Drive para revisarlo
        }
        d.tripStart = 0;
        if (log.isOpen()) {
            prefs.setFillProgress(d.fillRawGal, d.fillKm);
            prefs.setSpeedFactor(d.speedFactor);
            double odo = prefs.lim("odo");
            if (odo > 0 && d.tripKmObd > 0.05) {
                odo += d.tripKmObd;                       // el odómetro del tablero cuenta como la computadora
                prefs.setLim("odo", String.format(java.util.Locale.US, "%.1f", odo));
                log.event(String.format(java.util.Locale.US, "Odómetro estimado: %,.0f km", odo));
            }
            log.event("Fin del registro");
            log.close();
            DriveUploader.uploadPending(this);
        }
    }

    // ---------- alertas ----------
    private void evaluate() {
        List<AlertEngine.Alert> fresh = new ArrayList<>();
        d.alerts = alertEngine.evaluate(d, prefs, fresh);
        for (AlertEngine.Alert a : fresh) {
            log.event("ALERTA " + (a.level == AlertEngine.CRIT ? "CRÍTICA " : "") + a.text);
            notifyAlert(a);
        }
    }

    private void notifyAlert(AlertEngine.Alert a) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        Notification n = new Notification.Builder(this, CH_ALERT)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(a.level == AlertEngine.CRIT ? "⚠ PELIGRO" : "Aviso del motor")
                .setContentText(a.text)
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build();
        nm.notify(100 + Math.abs(a.key.hashCode() % 100), n);
        if (prefs.sound()) beep(a.level == AlertEngine.CRIT ? 3 : 1);
    }

    private void beep(int times) {
        new Thread(() -> {
            ToneGenerator tg = null;
            try {
                tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 95);
                for (int i = 0; i < times; i++) {
                    tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 500);
                    Thread.sleep(700);
                }
            } catch (Exception ignored) {
            } finally { if (tg != null) tg.release(); }
        }).start();
    }

    // ---------- publicar a pantalla / widget / notificación ----------
    private void status(String s) {
        d.status = s;
        publish(true);
    }

    private void publish(boolean force) {
        main.post(() -> { for (Listener l : listeners) l.onUpdate(); });
        long now = System.currentTimeMillis();
        if (force || now - lastWidget > 1000) {
            lastWidget = now;
            try { ObdWidget.push(this, d); } catch (Exception ignored) { }
        }
        if (force || now - lastNotif > 5000) {
            lastNotif = now;
            try { getSystemService(NotificationManager.class).notify(1, buildNotif(shortLine())); } catch (Exception ignored) { }
        }
    }

    private void postDtc(List<String> st, List<String> pe, String msg) {
        main.post(() -> { for (Listener l : listeners) l.onDtc(st, pe, msg); });
    }

    static String shortLine() {
        ObdData d = ObdData.I;
        if (!d.ecuUp) return d.status;
        StringBuilder s = new StringBuilder();
        Double rpm = d.get("rpm"), c = d.get("coolant"), v = d.volts();
        if (rpm != null) s.append(Math.round(rpm)).append(" rpm  ");
        if (c != null) s.append(Math.round(c)).append("°C  ");
        if (v != null) s.append(String.format(java.util.Locale.US, "%.1f V", v));
        if (!d.alerts.isEmpty()) s.append("  ⚠ ").append(d.alerts.get(0).text);
        return s.toString();
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification buildNotif(String text) {
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, ObdService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH_SVC)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Navara OBD")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp())
                .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_launcher), "Detener", stop).build())
                .build();
    }

    private void createChannels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH_SVC, "Conexión OBD", NotificationManager.IMPORTANCE_LOW));
        NotificationChannel al = new NotificationChannel(CH_ALERT, "Alertas del motor", NotificationManager.IMPORTANCE_HIGH);
        al.enableVibration(true);
        nm.createNotificationChannel(al);
    }

    private void sleepI(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (alive && !forceReconnect && System.currentTimeMillis() < end) {
            if (!commands.isEmpty() && d.linkUp) return;
            BleLink.sleep(200);
        }
    }
}
