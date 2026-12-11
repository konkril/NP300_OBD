package com.konkril.navaraobd;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@SuppressWarnings({"MissingPermission", "deprecation"})
public class MainActivity extends Activity implements ObdService.Listener {
    private static final int REQ_PERMS = 7;

    private Prefs prefs;
    private final ObdData d = ObdData.I;
    private final Handler h = new Handler(Looper.getMainLooper());

    private TextView statusText, statusDot, banner, moreText, tripBar;
    private LinearLayout gaugesPanel;
    private ScrollView morePanel;
    private Button btnMore;
    private GaugeView gRpm, gSpeed, gCool, gVolt, gBoost, gLoad, gFuel, gIat;
    private AlertDialog waitDlg;

    // ======================= UI =======================
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(8), dp(6), dp(8), dp(8));

        // Barra superior
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = text("●", 26, Color.GRAY);
        statusText = text("Iniciando…", 18, Color.rgb(200, 206, 212));
        statusText.setSingleLine(true);
        statusText.setPadding(dp(8), 0, dp(8), 0);
        top.addView(statusDot);
        top.addView(statusText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        btnMore = button("MÁS DATOS", v -> toggleMore());
        top.addView(btnMore);
        top.addView(button("CÓDIGOS", v -> readCodes()));
        top.addView(button("REGISTROS", v -> showLogs()));
        top.addView(button("AJUSTES", v -> showSettings()));
        top.addView(button("VEEPEAK", v -> pickDevice()));
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        // Banner de alerta
        banner = text("", 24, Color.WHITE);
        banner.setTypeface(Typeface.DEFAULT_BOLD);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(8), dp(6), dp(8), dp(6));
        banner.setVisibility(View.GONE);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = dp(4);
        root.addView(banner, bl);

        // Barra del viaje: km, consumo, rendimiento, costo
        tripBar = text("", 19, Color.rgb(200, 206, 212));
        tripBar.setGravity(Gravity.CENTER);
        tripBar.setSingleLine(true);
        tripBar.setPadding(dp(8), dp(4), dp(8), 0);
        root.addView(tripBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Contenido
        FrameLayout content = new FrameLayout(this);
        gaugesPanel = new LinearLayout(this);
        gaugesPanel.setOrientation(LinearLayout.VERTICAL);
        gRpm = new GaugeView(this, "RPM", "rpm", 0, 5000, 0);
        gSpeed = new GaugeView(this, "VELOCIDAD", "km/h", 0, 160, 0);
        gCool = new GaugeView(this, "TEMP. MOTOR", "°C", 40, 120, 0);
        gVolt = new GaugeView(this, "BATERÍA", "voltios", 10, 16, 1);
        gBoost = new GaugeView(this, "TURBO", "bar", -0.2, 1.6, 2);
        gLoad = new GaugeView(this, "CARGA MOTOR", "%", 0, 100, 0);
        gFuel = new GaugeView(this, "CONSUMO", "galones/hora", 0, 5, 2);
        gIat = new GaugeView(this, "AIRE ADMISIÓN", "°C", 0, 80, 0);
        gaugesPanel.addView(row(gRpm, gSpeed, gCool, gVolt), weight());
        gaugesPanel.addView(row(gBoost, gLoad, gFuel, gIat), weight());
        content.addView(gaugesPanel);

        morePanel = new ScrollView(this);
        LinearLayout moreBox = new LinearLayout(this);
        moreBox.setOrientation(LinearLayout.VERTICAL);
        Button bExp = button("EXPLORAR SENSORES (como Car Scanner)", v -> confirmExplore());
        bExp.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(60)));
        moreBox.addView(bExp);
        moreText = text("", 20, Color.WHITE);
        moreText.setTypeface(Typeface.MONOSPACE);
        moreText.setPadding(dp(12), dp(8), dp(12), dp(8));
        moreBox.addView(moreText);
        morePanel.addView(moreBox);
        morePanel.setVisibility(View.GONE);
        content.addView(morePanel);

        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        cl.topMargin = dp(6);
        root.addView(content, cl);
        setContentView(root);

        askPermissions();
    }

    @Override protected void onResume() {
        super.onResume();
        ObdService.listeners.add(this);
        DriveUploader.uploadPending(this);
        if (missingPerms().isEmpty() && !ObdService.isRunning()) ObdService.start(this);
        onUpdate();
    }

    @Override protected void onPause() {
        ObdService.listeners.remove(this);
        super.onPause();
    }

    private LinearLayout row(View... vs) {
        LinearLayout r = new LinearLayout(this);
        for (View v : vs) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            r.addView(v, lp);
        }
        return r;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setTextColor(Color.WHITE);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.rgb(36, 42, 50));
        g.setCornerRadius(dp(10));
        b.setBackground(g);
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(4), dp(4), 0, dp(4));
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    // ======================= actualizar datos =======================
    @Override public void onUpdate() {
        int dot = d.ecuUp ? GaugeView.OK : d.linkUp ? GaugeView.WARN : Color.GRAY;
        statusDot.setTextColor(dot);
        String st = d.status;
        if (d.ecuUp && d.cycleMs > 0) st += "  ·  " + d.cycleMs + " ms";
        if (Boolean.TRUE.equals(d.mil)) st += "  ·  CHECK ENGINE";
        statusText.setText(st);

        List<AlertEngine.Alert> al = d.alerts;
        if (al.isEmpty()) banner.setVisibility(View.GONE);
        else {
            boolean crit = al.get(0).level == AlertEngine.CRIT;
            StringBuilder s = new StringBuilder("⚠ ");
            for (int i = 0; i < al.size(); i++) { if (i > 0) s.append("   ·   "); s.append(al.get(i).text); }
            banner.setText(s);
            banner.setBackgroundColor(crit ? GaugeView.CRIT : Color.rgb(150, 100, 0));
            banner.setVisibility(View.VISIBLE);
        }

        Double rpm = d.get("rpm"), cool = d.get("coolant"), v = d.volts(), boost = d.boostBar(), iat = d.get("iat");
        gRpm.set(rpm, rpm != null && rpm > prefs.lim("rpm_max") ? GaugeView.WARN : GaugeView.OK);
        gSpeed.set(d.get("speed"), GaugeView.OK);
        int cl = GaugeView.OK;
        if (cool != null) {
            if (cool >= prefs.lim("cool_crit")) cl = GaugeView.CRIT;
            else if (cool >= prefs.lim("cool_warn")) cl = GaugeView.WARN;
        }
        gCool.set(cool, cl);
        gVolt.set(v, levelFor("volt", "volth"));
        gBoost.set(boost, boost != null && boost > prefs.lim("boost_max") ? GaugeView.WARN : GaugeView.OK);
        gLoad.set(d.get("load"), GaugeView.OK);
        gFuel.set(d.ecuUp ? d.galPerHour() : null, GaugeView.OK);
        tripBar.setText(tripLine());
        gIat.set(iat, iat != null && iat > prefs.lim("iat_max") ? GaugeView.WARN : GaugeView.OK);

        if (morePanel.getVisibility() == View.VISIBLE) moreText.setText(moreData());
    }

    private String tripLine() {
        if (!d.ecuUp && d.tripKm < 0.05) return "";
        StringBuilder s = new StringBuilder("VIAJE  ");
        s.append(String.format(Locale.US, "%.1f km", d.tripKm));
        if (d.tripStart > 0) s.append("  ·  ").append((System.currentTimeMillis() - d.tripStart) / 60000).append(" min");
        s.append(String.format(Locale.US, "  ·  %.2f gal", d.tripGal()));
        if (d.tripKmPerGal() > 0 && d.tripKm > 0.3)
            s.append(String.format(Locale.US, "  ·  %.1f km/gal", d.tripKmPerGal()));
        double price = prefs.lim("fuel_price");
        if (price > 0) s.append(String.format(Locale.US, "  ·  RD$ %,.0f", d.tripGal() * price));
        Double sp = d.get("speed");
        if (sp != null && sp > 5 && d.fuelLh > 0)
            s.append(String.format(Locale.US, "  ·  ahora %.0f km/gal", sp / (d.fuelLh / ObdData.GAL)));
        double odo = prefs.lim("odo");
        if (odo > 0) s.append(String.format(Locale.US, "  ·  ODO %,.0f", odo + d.tripKm));
        return s.toString();
    }

    private int levelFor(String... keys) {
        for (AlertEngine.Alert a : d.alerts)
            for (String k : keys) if (a.key.equals(k)) return a.level == AlertEngine.CRIT ? GaugeView.CRIT : GaugeView.WARN;
        return GaugeView.OK;
    }

    private void toggleMore() {
        boolean show = morePanel.getVisibility() != View.VISIBLE;
        morePanel.setVisibility(show ? View.VISIBLE : View.GONE);
        gaugesPanel.setVisibility(show ? View.GONE : View.VISIBLE);
        btnMore.setText(show ? "INDICADORES" : "MÁS DATOS");
        onUpdate();
    }

    private String moreData() {
        StringBuilder s = new StringBuilder();
        s.append(line("Voltaje (adaptador OBD)", LogWriter.fmt(d.get("volt"), 2), "V"));
        s.append(line("Turbo (MAP − atmosférica)", LogWriter.fmt(d.boostBar(), 2), "bar"));
        s.append(line("Consumo estimado", d.ecuUp ? LogWriter.fmt(d.galPerHour(), 2) : "--", "gal/h"));
        s.append(line("GPS", d.gpsFresh() ? String.format(Locale.US, "%.5f, %.5f · %s km/h · %.0f m",
                d.lat, d.lon, LogWriter.fmt(d.gpsKmh, 0), d.alt) : "sin señal", ""));
        for (Pid p : Pid.ALL) {
            String val;
            if (!d.ecuUp) val = "--";
            else if (!d.supported[p.pid]) val = "no lo da la ECU";
            else val = LogWriter.fmt(d.get(p.key), p.decimals);
            if (val.isEmpty()) val = "--";
            s.append(line(p.label, val, d.supported[p.pid] ? p.unit : ""));
        }
        s.append("\n— Datos propios de Nissan —\n");
        for (NPid n : NPid.ALL) {
            Double x = d.get(n.key);
            s.append(line(n.label, x == null ? "--" : LogWriter.fmt(x, n.decimals), n.unit));
        }
        s.append('\n');
        s.append(line("Check engine", d.mil == null ? "--" : (d.mil ? "ENCENDIDO" : "apagado"), ""));
        s.append(line("Códigos guardados", d.dtcCount < 0 ? "--" : String.valueOf(d.dtcCount), ""));
        if (!d.lastDtcs.isEmpty()) s.append(line("Últimos leídos", String.join(" ", d.lastDtcs), ""));
        s.append(line("Protocolo", d.protocol.isEmpty() ? "--" : d.protocol, ""));
        s.append(line("Adaptador", d.elmVersion.isEmpty() ? "--" : d.elmVersion, ""));
        s.append(line("Escáner elegido", prefs.deviceName().isEmpty() ? "ninguno" : prefs.deviceName() + " " + prefs.deviceAddr(), ""));
        s.append(line("Subida al Drive", DriveUploader.configured(this)
                ? (DriveUploader.pending(this) == 0 ? "al día" : DriveUploader.pending(this) + " archivo(s) en cola") : "sin configurar", ""));
        s.append(line("Modo estudio", prefs.study() ? "activo · " + prefs.studyIds().size() + " datos de Nissan" : "apagado", ""));
        s.append(line("Ciclo de lectura", d.cycleMs > 0 ? String.valueOf(d.cycleMs) : "--", "ms"));
        return s.toString();
    }

    private static String line(String label, String val, String unit) {
        StringBuilder l = new StringBuilder(label);
        while (l.length() < 30) l.append(' ');
        return l + " " + val + (unit.isEmpty() || val.equals("--") ? "" : " " + unit) + "\n";
    }

    // ======================= códigos de falla =======================
    private void readCodes() {
        if (!ObdService.isRunning()) { toast("Primero conecta el Veepeak"); return; }
        waitDlg = new AlertDialog.Builder(this).setTitle("Códigos de falla")
                .setMessage("Leyendo la computadora del motor…").setNegativeButton("Cerrar", null).show();
        ObdService.request("READ_DTC");
    }

    @Override public void onDtc(List<String> stored, List<String> pending, String msg) {
        if (waitDlg != null) { waitDlg.dismiss(); waitDlg = null; }
        if (isFinishing()) return;
        StringBuilder s = new StringBuilder();
        if (msg != null) s.append(msg).append("\n\n");
        if (stored != null) {
            s.append("Check engine: ").append(Boolean.TRUE.equals(d.mil) ? "ENCENDIDO" : "apagado").append("\n\n");
            s.append("GUARDADOS (").append(stored.size()).append("):\n");
            if (stored.isEmpty()) s.append("  ninguno ✓\n");
            for (String c : stored) s.append("  ").append(c).append(" – ").append(DtcDb.describe(c)).append('\n');
            s.append("\nPENDIENTES (").append(pending == null ? 0 : pending.size()).append("):\n");
            if (pending == null || pending.isEmpty()) s.append("  ninguno ✓\n");
            else for (String c : pending) s.append("  ").append(c).append(" – ").append(DtcDb.describe(c)).append('\n');
            s.append("\n(Quedan anotados en el registro del viaje)");
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Códigos de falla")
                .setMessage(s.toString()).setPositiveButton("Cerrar", null);
        if (stored != null && (!stored.isEmpty() || (pending != null && !pending.isEmpty()) || Boolean.TRUE.equals(d.mil)))
            b.setNeutralButton("Borrar códigos", (x, y) -> confirmClear());
        b.show();
    }

    private void confirmClear() {
        new AlertDialog.Builder(this).setTitle("¿Borrar códigos?")
                .setMessage("Apaga el check engine y reinicia los monitores de emisiones.\n\n"
                        + "Hazlo con el motor APAGADO y el contacto en ON. Si la falla es real, el código volverá.\n\n"
                        + "Recomendado: anota o sube el registro antes de borrar.")
                .setPositiveButton("Sí, borrar", (x, y) -> {
                    waitDlg = new AlertDialog.Builder(this).setTitle("Códigos de falla")
                            .setMessage("Borrando…").setNegativeButton("Cerrar", null).show();
                    ObdService.request("CLEAR_DTC");
                })
                .setNegativeButton("Cancelar", null).show();
    }

    // ======================= explorador =======================
    private void confirmExplore() {
        if (!d.ecuUp) { toast("Arranca el motor (o contacto en ON) y espera a que diga En línea"); return; }
        new AlertDialog.Builder(this).setTitle("Explorar sensores")
                .setMessage("Le pregunta a la computadora del motor todos los datos que se pueden leer, "
                        + "incluidos los propios de Nissan. Solo lee: no cambia nada.\n\n"
                        + "Tarda 2 a 4 minutos. Hazlo DETENIDO, con el motor encendido. "
                        + "Mientras tanto los indicadores se congelan.\n\n"
                        + "El resultado se guarda y se sube al Drive para convertirlo en indicadores nuevos.")
                .setPositiveButton("Explorar", (x, y) -> {
                    toast("Explorando… mira el avance arriba");
                    ObdService.request("EXPLORE");
                })
                .setNegativeButton("Cancelar", null).show();
    }

    @Override public void onInfo(String title, String msg) {
        if (isFinishing()) return;
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show();
    }

    // ======================= registros =======================
    private void showLogs() {
        List<File> files = LogWriter.list(this);
        if (files.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Registros de viaje")
                    .setMessage("Todavía no hay registros. Se crean solos cada vez que la ECU está en línea.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        String[] items = new String[files.size()];
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            items[i] = f.getName().replace("navara_", "") + "   (" + Math.max(1, f.length() / 1024) + " KB)";
        }
        new AlertDialog.Builder(this)
                .setTitle("Toca uno para compartir · copia en Descargas/NavaraOBD")
                .setItems(items, (x, i) -> share(java.util.Collections.singletonList(files.get(i))))
                .setNeutralButton("Compartir todos", (x, y) -> share(files))
                .setPositiveButton("Cerrar", null).show();
    }

    private void share(List<File> files) {
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : files) {
            Uri u = LogWriter.exportPublic(this, f);
            if (u != null) uris.add(u);
        }
        if (uris.isEmpty()) { toast("No se pudo copiar a Descargas"); return; }
        Intent i;
        if (uris.size() == 1) {
            i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/plain").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        i.putExtra(Intent.EXTRA_SUBJECT, "Registros Navara OBD");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "Subir a Google Drive / enviar"));
        } catch (Exception e) {
            toast("Copiados a Descargas/NavaraOBD (no hay app para compartir)");
        }
    }

    // ======================= ajustes =======================
    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(8));
        List<EditText> edits = new ArrayList<>();
        for (String[] l : Prefs.LIMITS) {
            TextView t = text(l[1], 16, Color.LTGRAY);
            t.setPadding(0, dp(8), 0, 0);
            box.addView(t);
            EditText e = new EditText(this);
            e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            e.setText(prefs.limRaw(l[0], l[2]));
            e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            box.addView(e);
            edits.add(e);
        }
        TextView tu = text("Enlace del script de Google Drive (vacío = el que trae la app)", 16, Color.LTGRAY);
        tu.setPadding(0, dp(12), 0, 0);
        box.addView(tu);
        EditText eUrl = new EditText(this);
        eUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        eUrl.setText(prefs.driveUrl());
        eUrl.setHint(DriveUploader.configured(this) ? "configurado ✓" : "https://script.google.com/macros/s/…/exec?token=…");
        eUrl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        box.addView(eUrl);
        CheckBox cbAuto = check("Conectar solo al encender la radio / abrir el widget", prefs.autoStart());
        CheckBox cbSound = check("Pitido en las alertas", prefs.sound());
        CheckBox cbLog = check("Guardar registro de cada viaje (para el Drive)", prefs.logging());
        CheckBox cbStudy = check("Modo estudio: leer y guardar los " + prefs.studyIds().size()
                + " datos de Nissan (para descifrarlos)", prefs.study());
        box.addView(cbAuto); box.addView(cbSound); box.addView(cbLog); box.addView(cbStudy);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        new AlertDialog.Builder(this).setTitle("Ajustes y umbrales de alerta").setView(sv)
                .setPositiveButton("Guardar", (x, y) -> {
                    for (int i = 0; i < Prefs.LIMITS.length; i++) {
                        String v = edits.get(i).getText().toString().trim().replace(',', '.');
                        try { Double.parseDouble(v); prefs.setLim(Prefs.LIMITS[i][0], v); } catch (Exception ignored) { }
                    }
                    prefs.setDriveUrl(eUrl.getText().toString());
                    DriveUploader.uploadPending(this);
                    prefs.setBool("auto_start", cbAuto.isChecked());
                    prefs.setBool("sound", cbSound.isChecked());
                    prefs.setBool("logging", cbLog.isChecked());
                    prefs.setBool("study", cbStudy.isChecked());
                    toast("Guardado");
                })
                .setNeutralButton(ObdService.isRunning() ? "Detener servicio" : "Iniciar servicio", (x, y) -> {
                    if (ObdService.isRunning()) ObdService.stop(this); else ObdService.start(this);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private CheckBox check(String s, boolean on) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        c.setChecked(on);
        c.setPadding(0, dp(10), 0, dp(10));
        return c;
    }

    // ======================= elegir Veepeak =======================
    private void pickDevice() {
        if (!missingPerms().isEmpty()) { askPermissions(); return; }
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null || !ad.isEnabled()) { toast("Enciende el Bluetooth de la radio"); return; }
        if (Build.VERSION.SDK_INT >= 28 && Build.VERSION.SDK_INT < 31) {
            LocationManager lm = getSystemService(LocationManager.class);
            if (lm != null && !lm.isLocationEnabled())
                toast("Activa la Ubicación: Android 10 la exige para buscar equipos BLE");
        }
        BluetoothLeScanner sc = ad.getBluetoothLeScanner();
        if (sc == null) { toast("BLE no disponible"); return; }

        final List<BluetoothDevice> devs = new ArrayList<>();
        final ArrayAdapter<String> names = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        final ScanCallback cb = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult r) {
                BluetoothDevice dev = r.getDevice();
                for (BluetoothDevice x : devs) if (x.getAddress().equals(dev.getAddress())) return;
                String n = dev.getName();
                if ((n == null || n.isEmpty()) && r.getScanRecord() != null) n = r.getScanRecord().getDeviceName();
                if (n == null || n.isEmpty()) return;     // los sin nombre no son el escáner
                String up = n.toUpperCase(Locale.US);
                boolean obd = up.contains("VEEPEAK") || up.contains("OBD") || up.contains("ELM") || up.contains("VLINK");
                String label = (obd ? "★ " : "") + n + "   " + dev.getAddress() + "   " + r.getRssi() + " dBm";
                if (obd) { devs.add(0, dev); names.insert(label, 0); }
                else { devs.add(dev); names.add(label); }
            }
        };
        try { sc.startScan(cb); } catch (Exception e) { toast("No se pudo buscar: " + e.getMessage()); return; }
        final Runnable stop = () -> { try { sc.stopScan(cb); } catch (Exception ignored) { } };
        h.postDelayed(stop, 20000);

        new AlertDialog.Builder(this)
                .setTitle("Buscando… (contacto en ON, Veepeak conectado)")
                .setAdapter(names, (x, i) -> {
                    stop.run();
                    BluetoothDevice dev = devs.get(i);
                    String n = names.getItem(i).replace("★ ", "").split("   ")[0];
                    prefs.setDevice(dev.getAddress(), n);
                    toast("Elegido: " + n);
                    if (ObdService.isRunning()) ObdService.reconnect(this); else ObdService.start(this);
                })
                .setNegativeButton("Cancelar", null)
                .setOnDismissListener(x -> stop.run())
                .show();
    }

    // ======================= permisos =======================
    private List<String> missingPerms() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            need.add(Manifest.permission.BLUETOOTH_SCAN);
            need.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        need.add(Manifest.permission.ACCESS_FINE_LOCATION);      // BLE en Android 9 y GPS del registro
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT < 29) need.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        List<String> miss = new ArrayList<>();
        for (String p : need) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) miss.add(p);
        return miss;
    }

    private void askPermissions() {
        List<String> miss = missingPerms();
        if (miss.isEmpty()) { afterPerms(); return; }
        requestPermissions(miss.toArray(new String[0]), REQ_PERMS);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code != REQ_PERMS) return;
        if (missingPerms().isEmpty()) afterPerms();
        else toast("Faltan permisos: Bluetooth/Ubicación para el Veepeak y Almacenamiento para los registros");
    }

    private void afterPerms() {
        if (!ObdService.isRunning()) ObdService.start(this);
        if (prefs.deviceAddr().isEmpty()) h.postDelayed(this::pickDevice, 400);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
