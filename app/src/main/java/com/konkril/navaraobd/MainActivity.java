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
import java.text.SimpleDateFormat;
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
    private LinearLayout tripsPanel;
    private int page = 0, period = 0;
    private final TextView[] tabs = new TextView[3];
    private final Button[] periodBtns = new Button[3];
    private TextView tripsList, tripsExtra, tankLine;
    private final java.util.Map<String, TextView> tiles = new java.util.HashMap<>();
    private long lastTripsRefresh;
    private GaugeView gRpm, gSpeed, gCool, gVolt, gBoost, gLoad, gFuel, gIat;
    private AlertDialog waitDlg;

    // ======================= UI =======================
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        if (!ObdService.isRunning()) { d.fillRawGal = prefs.fillRawGal(); d.fillKm = prefs.fillKm(); d.speedFactor = prefs.speedFactor(); }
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
        FrameLayout content = new SwipeFrame(this, dir -> showPage(Math.max(0, Math.min(2, page + dir))));
        gaugesPanel = new LinearLayout(this);
        gaugesPanel.setOrientation(LinearLayout.VERTICAL);
        gRpm = new GaugeView(this, "RPM", "rpm", 0, 5000, 0);
        gSpeed = new GaugeView(this, "VELOCIDAD REAL", "km/h", 0, 160, 0);
        gCool = new GaugeView(this, "TEMP. MOTOR", "°C", 40, 120, 0);
        gVolt = new GaugeView(this, "BATERÍA", "voltios", 10, 16, 1);
        gBoost = new GaugeView(this, "TURBO", "bar", -0.2, 1.6, 2);
        gLoad = new GaugeView(this, "CARGA MOTOR", "%", 0, 100, 0);
        gFuel = new GaugeView(this, "CONSUMO DEL VIAJE", "km por galón", 0, 60, 1);
        gIat = new GaugeView(this, "AIRE ADMISIÓN", "°C", 0, 80, 0);
        gaugesPanel.addView(row(gRpm, gSpeed, gCool, gVolt), weight());
        gaugesPanel.addView(row(gBoost, gLoad, gFuel, gIat), weight());
        content.addView(gaugesPanel);

        morePanel = new ScrollView(this);
        LinearLayout moreBox = new LinearLayout(this);
        moreBox.setOrientation(LinearLayout.VERTICAL);
        Button bExp = button("EXPLORAR SENSORES", v -> confirmExplore());
        bExp.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(60)));
        moreBox.addView(bExp);
        moreText = text("", 20, Color.WHITE);
        moreText.setTypeface(Typeface.MONOSPACE);
        moreText.setPadding(dp(12), dp(8), dp(12), dp(8));
        moreBox.addView(moreText);
        morePanel.addView(moreBox);
        morePanel.setVisibility(View.GONE);
        content.addView(morePanel);

        tripsPanel = buildTripsPanel();
        tripsPanel.setVisibility(View.GONE);
        content.addView(tripsPanel);

        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        cl.topMargin = dp(6);
        root.addView(content, cl);

        // Pestañas de abajo (también se cambia deslizando)
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setGravity(Gravity.CENTER);
        String[] names = {"INDICADORES", "VEHÍCULO", "RECORRIDOS Y GASTOS"};
        for (int i = 0; i < 3; i++) {
            final int pg = i;
            TextView t = text(names[i], 17, Color.GRAY);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> showPage(pg));
            tabs[i] = t;
            tabRow.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        root.addView(tabRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
        setContentView(root);
        showPage(0);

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
        gSpeed.set(d.speedReal(), GaugeView.OK);
        int cl = GaugeView.OK;
        if (cool != null) {
            if (cool >= prefs.lim("cool_crit")) cl = GaugeView.CRIT;
            else if (cool >= prefs.lim("cool_warn")) cl = GaugeView.WARN;
        }
        gCool.set(cool, cl);
        gVolt.set(v, levelFor("volt", "volth"));
        gBoost.set(boost, boost != null && boost > prefs.lim("boost_max") ? GaugeView.WARN : GaugeView.OK);
        gLoad.set(d.get("load"), GaugeView.OK);
        gFuel.set(d.ecuUp && d.tripKm > 0.5 && d.tripKmPerGal() > 0 ? d.tripKmPerGal() : null, GaugeView.OK);
        tripBar.setText(tripLine());
        gIat.set(iat, iat != null && iat > prefs.lim("iat_max") ? GaugeView.WARN : GaugeView.OK);

        if (page == 1) moreText.setText(moreData());
        if (page == 2) refreshTrips();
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

        double odo = prefs.lim("odo");
        if (odo > 0) s.append(String.format(Locale.US, "  ·  ODO %,.0f", odo + d.tripKmObd));
        return s.toString();
    }

    private int levelFor(String... keys) {
        for (AlertEngine.Alert a : d.alerts)
            for (String k : keys) if (a.key.equals(k)) return a.level == AlertEngine.CRIT ? GaugeView.CRIT : GaugeView.WARN;
        return GaugeView.OK;
    }

    private void showPage(int p) {
        page = p;
        gaugesPanel.setVisibility(p == 0 ? View.VISIBLE : View.GONE);
        morePanel.setVisibility(p == 1 ? View.VISIBLE : View.GONE);
        tripsPanel.setVisibility(p == 2 ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 3; i++) {
            tabs[i].setTextColor(i == p ? GaugeView.OK : Color.GRAY);
            tabs[i].setText((i == p ? "● " : "○ ") + tabs[i].getText().toString().replaceAll("^[●○] ", ""));
        }
        lastTripsRefresh = 0;
        onUpdate();
    }

    // ======================= recorridos y gastos =======================
    private LinearLayout buildTripsPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        LinearLayout periods = new LinearLayout(this);
        String[] pn = {"HOY", "ESTA SEMANA", "ESTE MES"};
        for (int i = 0; i < 3; i++) {
            final int pi = i;
            Button b = button(pn[i], v -> { period = pi; lastTripsRefresh = 0; refreshTrips(); });
            b.setLayoutParams(new LinearLayout.LayoutParams(0, dp(56), 1));
            periodBtns[i] = b;
            periods.addView(b);
        }
        panel.addView(periods);

        String[][] grid = {{"km", "KILÓMETROS"}, {"gal", "GALONES"}, {"rd", "GASTO RD$"},
                           {"kmgal", "KM POR GALÓN"}, {"time", "MANEJANDO"}, {"trips", "VIAJES"}};
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int c = 0; c < 3; c++) {
                String[] g = grid[r * 3 + c];
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.rgb(22, 26, 31));
                bg.setCornerRadius(dp(14));
                tile.setBackground(bg);
                TextView val = text("--", 34, Color.WHITE);
                val.setTypeface(Typeface.DEFAULT_BOLD);
                val.setGravity(Gravity.CENTER);
                TextView lab = text(g[1], 15, Color.rgb(160, 168, 176));
                lab.setGravity(Gravity.CENTER);
                tile.addView(val);
                tile.addView(lab);
                tiles.put(g[0], val);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(tile, lp);
            }
            panel.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        }

        LinearLayout tankRow = new LinearLayout(this);
        tankRow.setGravity(Gravity.CENTER_VERTICAL);
        tankLine = text("", 18, Color.WHITE);
        tankLine.setPadding(dp(8), 0, dp(8), 0);
        tankRow.addView(tankLine, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button bFill = button("⛽ LLENÉ EL TANQUE", v -> fillDialog());
        bFill.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(56)));
        GradientDrawable fb = new GradientDrawable();
        fb.setColor(Color.rgb(30, 110, 70));
        fb.setCornerRadius(dp(10));
        bFill.setBackground(fb);
        tankRow.addView(bFill);
        panel.addView(tankRow);

        tripsExtra = text("", 18, Color.rgb(200, 206, 212));
        tripsExtra.setGravity(Gravity.CENTER);
        tripsExtra.setPadding(0, dp(4), 0, dp(4));
        panel.addView(tripsExtra);

        ScrollView sv = new ScrollView(this);
        tripsList = text("", 17, Color.rgb(200, 206, 212));
        tripsList.setTypeface(Typeface.MONOSPACE);
        tripsList.setPadding(dp(12), 0, dp(12), dp(4));
        sv.addView(tripsList);
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.9f));
        return panel;
    }

    private String tankStatus() {
        if (prefs.fillTime() == 0) return "Tanque: toca el botón la próxima vez que llenes y la app empieza a contar.";
        double used = d.fillRawGal * prefs.lim("fuel_cal");
        double tank = prefs.lim("tank_gal");
        double left = Math.max(0, tank - used);
        double kmg = d.fillKm > 20 && used > 0.3 ? d.fillKm / used : 43;
        return String.format(Locale.US, "Tanque: usados %.1f gal desde el %s · quedan ≈ %.1f gal ≈ %,.0f km",
                used, new SimpleDateFormat("dd/MM", Locale.US).format(new java.util.Date(prefs.fillTime())), left, left * kmg);
    }

    /** Al llenar: con los galones reales la app ajusta sola su cálculo de consumo. */
    private void fillDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(8));
        EditText eGal = field(box, "Galones que echaste (hasta que la bomba cortó)", "");
        EditText eRd = field(box, "Monto pagado RD$ (opcional, actualiza el precio)", "");
        EditText eOdo = field(box, "Odómetro del tablero (opcional)", "");
        new AlertDialog.Builder(this).setTitle("⛽ Llené el tanque").setView(box)
                .setPositiveButton("Guardar", (x, y) -> saveFill(num(eGal), num(eRd), num(eOdo)))
                .setNegativeButton("Cancelar", null).show();
    }

    private EditText field(LinearLayout box, String label, String val) {
        TextView t = text(label, 16, Color.LTGRAY);
        t.setPadding(0, dp(10), 0, 0);
        box.addView(t);
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        e.setText(val);
        box.addView(e);
        return e;
    }

    private static double num(EditText e) {
        try { return Double.parseDouble(e.getText().toString().trim().replace(",", "")); } catch (Exception x) { return 0; }
    }

    private void saveFill(double gal, double rd, double odoIn) {
        if (gal <= 0) { toast("Pon los galones"); return; }
        boolean first = prefs.fillTime() == 0;
        double raw = d.fillRawGal, km = d.fillKm, oldCal = prefs.lim("fuel_cal"), newCal = oldCal;
        StringBuilder msg = new StringBuilder();
        if (!first && raw > 2) {
            double c = Math.max(0.7, Math.min(2.0, gal / raw));
            newCal = raw >= 8 ? c : (oldCal + c) / 2;          // tanques cortos pesan la mitad
            prefs.setLim("fuel_cal", String.format(Locale.US, "%.3f", newCal));
            msg.append(String.format(Locale.US, "Desde el llenado anterior: %.0f km reales con %.2f galones = %.1f km/gal.%n"
                    + "La app había calculado %.2f gal; calibración ajustada de %.2f a %.2f.", km, gal, km / gal, raw * oldCal, oldCal, newCal));
        } else if (first) {
            msg.append("Listo. Desde ahora la app cuenta lo que gastas hasta el próximo llenado y se calibra sola.");
        } else {
            msg.append("Guardado. Fue muy poco recorrido para calibrar; se usará en el próximo llenado.");
        }
        if (rd > 0) {
            prefs.setLim("fuel_price", String.format(Locale.US, "%.2f", rd / gal));
            msg.append(String.format(Locale.US, "%nPrecio actualizado: RD$ %.2f por galón.", rd / gal));
        }
        if (odoIn > 0) prefs.setLim("odo", String.format(Locale.US, "%.0f", odoIn - d.tripKmObd));
        try {
            File f = new File(getFilesDir(), "navara_llenados.csv");
            boolean isNew = !f.exists();
            try (java.io.FileWriter w = new java.io.FileWriter(f, true)) {
                if (isNew) w.write("fecha,galones,rd,precio,odometro,km_reales,km_gal_real,galones_app,calibracion\n");
                w.write(String.format(Locale.US, "%s,%.3f,%.0f,%.2f,%.0f,%.1f,%.1f,%.3f,%.3f%n",
                        new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new java.util.Date()), gal, rd,
                        rd > 0 ? rd / gal : 0, odoIn, first ? 0 : km, first || gal <= 0 ? 0 : km / gal, raw * oldCal, newCal));
            }
            DriveUploader.uploadSnapshot(this, f);
        } catch (Exception ignored) { }
        d.fillRawGal = 0; d.fillKm = 0;
        prefs.resetFill();
        new AlertDialog.Builder(this).setTitle("⛽ Tanque lleno").setMessage(msg.toString()).setPositiveButton("OK", null).show();
        lastTripsRefresh = 0;
        refreshTrips();
    }

    private void refreshTrips() {
        long now = System.currentTimeMillis();
        if (now - lastTripsRefresh < 3000) return;
        lastTripsRefresh = now;
        for (int i = 0; i < 3; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(i == period ? Color.rgb(30, 110, 70) : Color.rgb(36, 42, 50));
            g.setCornerRadius(dp(10));
            periodBtns[i].setBackground(g);
        }
        double price = prefs.lim("fuel_price");
        List<TripHistory.Trip> all = TripHistory.load(this);
        if (d.ecuUp && d.tripStart > 0) all.add(TripHistory.fromLive(d, price));   // el viaje de ahora también cuenta
        long from = TripHistory.periodStart(period);
        TripHistory.Totals t = TripHistory.totals(all, from);

        tiles.get("km").setText(String.format(Locale.US, "%,.1f", t.km));
        tiles.get("gal").setText(String.format(Locale.US, "%.2f", t.gal));
        tiles.get("rd").setText(price > 0 ? String.format(Locale.US, "%,.0f", t.cost) : "--");
        tiles.get("kmgal").setText(t.kmPerGal() > 0 && t.km > 1 ? String.format(Locale.US, "%.1f", t.kmPerGal()) : "--");
        long mins = Math.round(t.runMin);
        tiles.get("time").setText(mins >= 60 ? (mins / 60) + " h " + (mins % 60) + " m" : mins + " min");
        tiles.get("trips").setText(String.valueOf(t.trips));

        StringBuilder ex = new StringBuilder();
        if (t.runMin > 0.5) {
            ex.append(String.format(Locale.US, "Velocidad promedio %.0f km/h  ·  máxima %.0f km/h  ·  en ralentí %.0f%% del tiempo",
                    t.avgSpeed(), t.vmax, t.idlePct()));
            if (period > 0 && t.km > 0) {
                int days = (int) Math.max(1, (now - from) / 86_400_000L + 1);
                ex.append(String.format(Locale.US, "\nPromedio por día: %.1f km · RD$ %,.0f", t.km / days, t.cost / days));
            }
        } else ex.append("Todavía no hay recorridos en este periodo.");
        tripsExtra.setText(ex);
        tankLine.setText(tankStatus());

        SimpleDateFormat df = new SimpleDateFormat("EEE dd/MM HH:mm", new Locale("es"));
        StringBuilder l = new StringBuilder();
        for (int i = all.size() - 1; i >= 0; i--) {
            TripHistory.Trip x = all.get(i);
            if (x.start < from) continue;
            l.append(String.format(Locale.US, "%-16s %6.1f km  %5.2f gal  RD$ %,6.0f  %3.0f min%s%n",
                    df.format(new java.util.Date(x.start)), x.km, x.gal, x.cost, x.runMin, x.live ? "  ← ahora" : ""));
        }
        tripsList.setText(l);
    }

    private String moreData() {
        StringBuilder s = new StringBuilder();
        s.append("Nissan NP300 Frontier D23 · YD25DDTi 2488 cc · manual 6 vel. · 08/2016 · gomas 265/70R17\n");
        double odo = prefs.lim("odo"), oil = prefs.lim("oil_next");
        if (odo > 0) {
            double now = odo + d.tripKmObd;
            s.append(line("Odómetro del tablero", String.format(Locale.US, "%,.0f", now), "km"));
            if (oil > 0) {
                double left = oil - now;
                s.append(line("Cambio de aceite", left > 0
                        ? String.format(Locale.US, "faltan %,.0f km de tablero (≈ %,.0f km reales)", left, left * d.speedFactor)
                        : String.format(Locale.US, "¡VENCIDO hace %,.0f km!", -left), ""));
            }
        } else s.append("(Pon el odómetro en AJUSTES para ver km y cambio de aceite)\n");
        s.append(line("Corrección de velocidad (GPS)", String.format(Locale.US, "+%.1f %%", (d.speedFactor - 1) * 100),
                "el tablero marca de menos"));
        s.append('\n');
        s.append("— Motor —\n");
        if (!d.ecuUp) s.append("(conecta y pon el contacto en ON para ver los datos)\n");
        else {
            Double sr = d.speedReal();
            if (sr != null) s.append(line("Velocidad real / computadora", String.format(Locale.US, "%.0f / %s", sr,
                    LogWriter.fmt(d.get("speed"), 0)), "km/h"));
            for (Pid p : Pid.ALL) {
                if (!d.supported[p.pid] || p.key.equals("speed")) continue;
                Double x = d.get(p.key);
                if (x == null) continue;
                s.append(line(p.label, LogWriter.fmt(x, p.decimals), p.unit));
            }
            Double b = d.boostBar();
            if (b != null) s.append(line("Turbo", LogWriter.fmt(b, 2), "bar"));
            s.append(line("Consumo ahora", LogWriter.fmt(d.galPerHour(), 2), "gal/h"));
            boolean any = false;
            for (NPid n : NPid.ALL) {
                Double x = d.get(n.key);
                if (x == null) continue;
                if (!any) { s.append("\n— Datos propios de Nissan —\n"); any = true; }
                s.append(line(n.label, LogWriter.fmt(x, n.decimals), n.unit));
            }
        }
        s.append("\n— Estado —\n");
        s.append(line("Check engine", d.mil == null ? "--" : (d.mil ? "ENCENDIDO" : "apagado"), ""));
        Double v = d.volts();
        if (v != null) s.append(line("Batería", LogWriter.fmt(v, 2), "V"));
        if (d.gpsFresh()) s.append(line("GPS", String.format(Locale.US, "%s km/h · altura %.0f m", LogWriter.fmt(d.gpsKmh, 0), d.alt), ""));
        s.append(line("Adaptador", d.elmVersion.isEmpty() ? "--" : d.elmVersion + " · " + d.protocol, ""));
        s.append(line("Subida al Drive", DriveUploader.configured(this)
                ? (DriveUploader.pending(this) == 0 ? "al día" : DriveUploader.pending(this) + " archivo(s) en cola") : "sin configurar", ""));
        s.append(line("Modo estudio", prefs.study() ? "activo" : "apagado", ""));
        return s.toString();
    }

    private static String line(String label, String val, String unit) {
        StringBuilder l = new StringBuilder(label);
        while (l.length() < 30) l.append(' ');
        return l + " " + val + (unit.isEmpty() || val.equals("--") ? "" : " " + unit) + "\n";
    }

    // ======================= códigos de falla =======================
    // ======================= pantalla de códigos =======================
    private android.app.Dialog dtcDlg;
    private LinearLayout dtcEngine, dtcModules;
    private TextView dtcMil, dtcStatus;

    private void readCodes() {
        if (!ObdService.isRunning()) { toast("Primero conecta el Veepeak"); return; }
        if (dtcDlg == null || !dtcDlg.isShowing()) buildDtcScreen();
        dtcStatus.setText("Leyendo la computadora del motor…");
        ObdService.request("READ_DTC");
    }

    private void buildDtcScreen() {
        dtcDlg = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(12), dp(8), dp(12), dp(8));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("CÓDIGOS DE FALLA", 24, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.addView(button("LEER MOTOR", v -> { dtcStatus.setText("Leyendo…"); ObdService.request("READ_DTC"); }));
        head.addView(button("BORRAR MOTOR", v -> confirmClear()));
        head.addView(button("OTROS MÓDULOS", v -> confirmModules()));
        head.addView(button("✕ CERRAR", v -> dtcDlg.dismiss()));
        root.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        dtcMil = text("", 22, Color.WHITE);
        dtcMil.setTypeface(Typeface.DEFAULT_BOLD);
        dtcMil.setGravity(Gravity.CENTER);
        dtcMil.setPadding(dp(8), dp(10), dp(8), dp(10));
        root.addView(dtcMil);
        dtcStatus = text("", 17, Color.rgb(160, 168, 176));
        dtcStatus.setPadding(dp(4), dp(4), dp(4), dp(4));
        root.addView(dtcStatus);

        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(section("MOTOR"));
        dtcEngine = new LinearLayout(this);
        dtcEngine.setOrientation(LinearLayout.VERTICAL);
        box.addView(dtcEngine);
        box.addView(section("OTROS MÓDULOS (bolsas de aire, tablero, ABS, carrocería)"));
        dtcModules = new LinearLayout(this);
        dtcModules.setOrientation(LinearLayout.VERTICAL);
        TextView hint = text("Toca OTROS MÓDULOS para buscarlos (tarda 1–2 minutos, solo lectura).", 17, Color.GRAY);
        hint.setPadding(dp(8), dp(4), dp(8), dp(8));
        dtcModules.addView(hint);
        box.addView(dtcModules);
        sv.addView(box);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        dtcDlg.setContentView(root);
        dtcDlg.show();
        setMil();
    }

    private TextView section(String t) {
        TextView v = text(t, 18, GaugeView.OK);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(dp(4), dp(14), dp(4), dp(6));
        return v;
    }

    private void setMil() {
        if (dtcMil == null) return;
        boolean on = Boolean.TRUE.equals(d.mil);
        dtcMil.setText(d.mil == null ? "Check engine: --" : on ? "⚠ CHECK ENGINE ENCENDIDO" : "✓ Check engine apagado");
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? Color.rgb(120, 20, 20) : Color.rgb(20, 70, 40));
        g.setCornerRadius(dp(12));
        dtcMil.setBackground(g);
    }

    /** Tarjeta de un código: grande, con color según su estado. */
    private View dtcCard(String code, String desc, String state) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.rgb(22, 26, 31));
        g.setCornerRadius(dp(12));
        int col = state.startsWith("ACTIVO") || state.equals("guardado") ? GaugeView.CRIT
                : state.equals("pendiente") ? GaugeView.WARN : Color.rgb(140, 148, 156);
        g.setStroke(dp(2), col);
        c.setBackground(g);
        TextView tc = text(code, 28, col);
        tc.setTypeface(Typeface.DEFAULT_BOLD);
        tc.setMinWidth(dp(170));
        c.addView(tc);
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        TextView td = text(desc, 19, Color.WHITE);
        TextView ts = text(state.toUpperCase(Locale.US), 15, col);
        right.addView(td);
        right.addView(ts);
        c.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        c.setLayoutParams(lp);
        return c;
    }

    private View okCard(String t) {
        TextView v = text("✓ " + t, 19, GaugeView.OK);
        v.setPadding(dp(14), dp(10), dp(14), dp(10));
        return v;
    }

    @Override public void onDtc(List<String> stored, List<String> pending, String msg) {
        if (waitDlg != null) { waitDlg.dismiss(); waitDlg = null; }
        if (isFinishing()) return;
        if (dtcDlg == null || !dtcDlg.isShowing()) buildDtcScreen();
        setMil();
        dtcStatus.setText(msg != null ? msg : "Leído a las " + new SimpleDateFormat("HH:mm", Locale.US).format(new java.util.Date())
                + " · quedan anotados en el registro del viaje");
        if (stored == null) return;
        dtcEngine.removeAllViews();
        for (String c : stored) dtcEngine.addView(dtcCard(c, DtcDb.describe(c), "guardado"));
        if (pending != null) for (String c : pending) dtcEngine.addView(dtcCard(c, DtcDb.describe(c), "pendiente"));
        if (stored.isEmpty() && (pending == null || pending.isEmpty())) dtcEngine.addView(okCard("Sin códigos en el motor"));
    }

    private void confirmModules() {
        if (!d.ecuUp) { toast("Pon el contacto en ON y espera a que diga En línea"); return; }
        new AlertDialog.Builder(this).setTitle("Leer otros módulos")
                .setMessage("La app buscará la bolsa de aire, el tablero, el ABS y la carrocería y les pedirá sus códigos.\n\n"
                        + "Solo lee, no borra nada. Tarda 1 a 2 minutos; hazlo detenido.")
                .setPositiveButton("Buscar", (x, y) -> {
                    dtcModules.removeAllViews();
                    dtcStatus.setText("Buscando módulos…");
                    ObdService.request("MODULES");
                })
                .setNegativeButton("Cancelar", null).show();
    }

    @Override public void onProgress(String msg) {
        if (dtcStatus != null) dtcStatus.setText(msg);
    }

    @Override public void onModules(List<ModuleScan.Module> mods, String msg) {
        if (dtcDlg == null || !dtcDlg.isShowing()) buildDtcScreen();
        dtcModules.removeAllViews();
        dtcStatus.setText(msg != null ? msg : mods.size() + " módulo(s) contestaron · resultado guardado y enviado al Drive");
        for (ModuleScan.Module m : mods) {
            TextView name = text(m.name, 19, Color.WHITE);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setPadding(dp(8), dp(10), dp(8), dp(2));
            dtcModules.addView(name);
            if (!m.dtcRead) dtcModules.addView(okCard("Contestó, pero no entrega códigos de esta forma (lo reviso con el archivo)"));
            else if (m.dtcs.isEmpty()) dtcModules.addView(okCard("Sin códigos"));
            for (ModuleScan.Dtc t : m.dtcs) dtcModules.addView(dtcCard(t.code, ModuleScan.describe(t.code, m), t.state));
        }
    }

    private void confirmClear() {
        new AlertDialog.Builder(this).setTitle("¿Borrar códigos del motor?")
                .setMessage("Apaga el check engine y reinicia los monitores de emisiones.\n\n"
                        + "Hazlo con el motor APAGADO y el contacto en ON. Si la falla es real, el código volverá.\n\n"
                        + "No borra los de la bolsa de aire ni de otros módulos.")
                .setPositiveButton("Sí, borrar", (x, y) -> {
                    dtcStatus.setText("Borrando…");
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
