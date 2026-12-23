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

    private TextView statusText, statusDot, banner, tripBar;
    private LinearLayout moreBox;
    private LinearLayout gaugesPanel;
    private ScrollView morePanel;
    private LinearLayout tripsPanel;
    private int page = 0, period = 0;
    private final TextView[] tabs = new TextView[3];
    private final Button[] periodBtns = new Button[3];
    private TextView tripsList, tripsExtra, tankLine, liveHead;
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
        top.addView(button("MÁS DATOS", v -> showMore()));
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
        tripBar.setVisibility(View.GONE);      // el viaje ahora vive en la pantalla de consumo

        // Contenido
        FrameLayout content = new SwipeFrame(this, dir -> showPage(Math.max(0, Math.min(1, page + dir))));
        gaugesPanel = new LinearLayout(this);
        gaugesPanel.setOrientation(LinearLayout.VERTICAL);
        gRpm = new GaugeView(this, "RPM", "rpm", 0, 5000, 0);
        gSpeed = new GaugeView(this, "VELOCIDAD REAL", "km/h", 0, 160, 0);
        gCool = new GaugeView(this, "TEMP. MOTOR", "°C", 40, 120, 0);
        gVolt = new GaugeView(this, "BATERÍA", "voltios", 10, 16, 1);
        gBoost = new GaugeView(this, "TURBO", "bar", -0.2, 1.6, 2);
        gLoad = new GaugeView(this, "CARGA MOTOR", "%", 0, 100, 0);
        gFuel = new GaugeView(this, "ACELERADOR", "% del pedal", 0, 100, 0);
        gIat = new GaugeView(this, "AIRE ADMISIÓN", "°C", 0, 80, 0);
        gaugesPanel.addView(row(gRpm, gSpeed, gCool, gVolt), weight());
        gaugesPanel.addView(row(gBoost, gLoad, gFuel, gIat), weight());
        content.addView(gaugesPanel);

        morePanel = new ScrollView(this);
        moreBox = new LinearLayout(this);
        moreBox.setOrientation(LinearLayout.VERTICAL);
        moreBox.setPadding(dp(4), dp(4), dp(4), dp(12));
        morePanel.addView(moreBox);
        // MÁS DATOS se abre con su botón (pantalla aparte)

        tripsPanel = buildTripsPanel();
        tripsPanel.setVisibility(View.GONE);
        content.addView(tripsPanel);

        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        cl.topMargin = dp(6);
        root.addView(content, cl);

        // Pestañas de abajo (también se cambia deslizando)
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setGravity(Gravity.CENTER);
        String[] names = {"TÉCNICO", "CONSUMO Y GASTOS"};
        for (int i = 0; i < 2; i++) {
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
        SheetSync.sync(this, false);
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
        Double ped = d.get("n_pedal") != null ? d.get("n_pedal") : d.get("throttle");
        gFuel.set(ped, GaugeView.OK);
        tripBar.setText(tripLine());
        gIat.set(iat, iat != null && iat > prefs.lim("iat_max") ? GaugeView.WARN : GaugeView.OK);

        if (moreDlg != null && moreDlg.isShowing()) refreshMore();
        if (page == 1) refreshTrips();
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
        tripsPanel.setVisibility(p == 1 ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 2; i++) {
            tabs[i].setTextColor(i == p ? GaugeView.OK : Color.GRAY);
            tabs[i].setText((i == p ? "● " : "○ ") + tabs[i].getText().toString().replaceAll("^[●○] ", ""));
        }
        lastTripsRefresh = 0;
        onUpdate();
    }

    // ======================= MÁS DATOS (pantalla aparte) =======================
    private android.app.Dialog moreDlg;

    private void showMore() {
        if (moreDlg == null) {
            moreDlg = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(Color.BLACK);
            root.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = text("DATOS DEL VEHÍCULO", 24, Color.WHITE);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            head.addView(button("EXPLORAR SENSORES", v -> confirmExplore()));
            head.addView(button("✕ CERRAR", v -> moreDlg.dismiss()));
            root.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
            if (morePanel.getParent() != null) ((ViewGroup) morePanel.getParent()).removeView(morePanel);
            morePanel.setVisibility(View.VISIBLE);
            root.addView(morePanel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            moreDlg.setContentView(root);
        }
        refreshMore();
        moreDlg.show();
    }

    // ======================= recorridos y gastos =======================
    private LinearLayout buildTripsPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        // --- Viaje actual ---
        liveHead = text("VIAJE ACTUAL", 17, GaugeView.OK);
        liveHead.setTypeface(Typeface.DEFAULT_BOLD);
        liveHead.setPadding(dp(6), 0, 0, 0);
        panel.addView(liveHead);
        panel.addView(tileRow(new String[][]{{"l_rend", "RENDIMIENTO km/gal"}, {"l_cons", "CONSUMO gal / 100 km"},
                {"l_gal", "GALONES"}, {"l_rd", "GASTO RD$"}}), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // --- Periodos ---
        LinearLayout periods = new LinearLayout(this);
        String[] pn = {"HOY", "ESTA SEMANA", "ESTE MES"};
        for (int i = 0; i < 3; i++) {
            final int pi = i;
            Button b = button(pn[i], v -> { period = pi; lastTripsRefresh = 0; refreshTrips(); });
            b.setLayoutParams(new LinearLayout.LayoutParams(0, dp(52), 1));
            periodBtns[i] = b;
            periods.addView(b);
        }
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(6);
        panel.addView(periods, plp);
        panel.addView(tileRow(new String[][]{{"km", "KILÓMETROS"}, {"gal", "GALONES"}, {"rd", "GASTO RD$"},
                {"kmgal", "RENDIMIENTO km/gal"}}), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        tripsExtra = text("", 17, Color.rgb(200, 206, 212));
        tripsExtra.setGravity(Gravity.CENTER);
        panel.addView(tripsExtra);
        tankLine = text("", 17, Color.WHITE);
        tankLine.setGravity(Gravity.CENTER);
        tankLine.setPadding(0, dp(2), 0, dp(2));
        panel.addView(tankLine);

        ScrollView sv = new ScrollView(this);
        tripsList = text("", 16, Color.rgb(200, 206, 212));
        tripsList.setTypeface(Typeface.MONOSPACE);
        tripsList.setPadding(dp(12), 0, dp(12), dp(4));
        sv.addView(tripsList);
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.8f));
        return panel;
    }

    private LinearLayout tileRow(String[][] items) {
        LinearLayout row = new LinearLayout(this);
        for (String[] g : items) {
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.rgb(22, 26, 31));
            bg.setCornerRadius(dp(14));
            tile.setBackground(bg);
            TextView val = text("--", 32, Color.WHITE);
            val.setTypeface(Typeface.DEFAULT_BOLD);
            val.setGravity(Gravity.CENTER);
            TextView lab = text(g[1], 14, Color.rgb(160, 168, 176));
            lab.setGravity(Gravity.CENTER);
            tile.addView(val);
            tile.addView(lab);
            tiles.put(g[0], val);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            row.addView(tile, lp);
        }
        return row;
    }

    private String tankStatus() {
        long ft = prefs.fillTime();
        String info = SheetSync.lastInfo(this);
        if (ft == 0) return DriveUploader.configured(this)
                ? "Tanque: esperando leer tus cargas de Flota Pro (necesita internet y el script actualizado)."
                : "Tanque: sin conexión con Flota Pro.";
        double used = d.fillRawGal * prefs.lim("fuel_cal");
        double kmTab = d.speedFactor > 0.5 ? d.fillKm / d.speedFactor : d.fillKm;
        double price = prefs.lim("fuel_price");
        String rend = d.fillKm > 5 && used > 0.1 ? String.format(Locale.US, " · %.0f km/gal", d.fillKm / used) : "";
        return String.format(Locale.US, "Desde el llenado del %s: %,.0f km reales (≈ %,.0f en tablero) · %.1f gal%s · RD$ %,.0f",
                new SimpleDateFormat("dd/MM", Locale.US).format(new java.util.Date(ft)), d.fillKm, kmTab, used, rend, used * price)
                + (info.isEmpty() ? "" : "\n" + info);
    }

    private static String f1(double v) { return String.format(Locale.US, "%.1f", v); }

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
        double price = prefs.lim("fuel_price"), cal = prefs.lim("fuel_cal");

        // Viaje actual
        boolean live = d.tripStart > 0 && d.ecuUp;
        double gal = d.tripGal();
        tiles.get("l_rend").setText(live && d.tripKm > 0.5 && gal > 0.01 ? f1(d.tripKm / gal) : "--");
        tiles.get("l_cons").setText(live && d.tripKm > 0.5 ? String.format(Locale.US, "%.2f", gal * 100 / d.tripKm) : "--");
        tiles.get("l_gal").setText(live ? String.format(Locale.US, "%.2f", gal) : "--");
        tiles.get("l_rd").setText(live && price > 0 ? String.format(Locale.US, "%,.0f", gal * price) : "--");
        liveHead.setText(live ? String.format(Locale.US, "VIAJE ACTUAL  ·  %.1f km  ·  %d min  ·  ahora %.2f gal/h",
                d.tripKm, (now - d.tripStart) / 60000, d.galPerHour()) : "VIAJE ACTUAL  ·  sin viaje en curso");

        // Periodo
        List<TripHistory.Trip> all = TripHistory.load(this);
        if (live) all.add(TripHistory.fromLive(d, price, cal));
        long from = TripHistory.periodStart(period);
        TripHistory.Totals t = TripHistory.totals(all, from);
        tiles.get("km").setText(String.format(Locale.US, "%,.1f", t.km));
        tiles.get("gal").setText(String.format(Locale.US, "%.2f", t.gal));
        tiles.get("rd").setText(price > 0 ? String.format(Locale.US, "%,.0f", t.cost) : "--");
        tiles.get("kmgal").setText(t.kmPerGal() > 0 && t.km > 1 ? f1(t.kmPerGal()) : "--");

        StringBuilder ex = new StringBuilder();
        if (t.runMin > 0.5) {
            long mins = Math.round(t.runMin);
            ex.append(t.trips).append(t.trips == 1 ? " viaje" : " viajes").append("  ·  ")
              .append(mins >= 60 ? (mins / 60) + " h " + (mins % 60) + " min" : mins + " min").append(" manejando");
            ex.append(String.format(Locale.US, "  ·  prom. %.0f km/h  ·  máx. %.0f km/h  ·  ralentí %.0f%%", t.avgSpeed(), t.vmax, t.idlePct()));
            if (t.km > 0.5) ex.append(String.format(Locale.US, "  ·  %.2f gal/100 km", t.gal * 100 / t.km));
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
            l.append(String.format(Locale.US, "%-16s %6.1f km  %5.2f gal  %5s km/gal  RD$ %,5.0f  %3.0f min%s%n",
                    df.format(new java.util.Date(x.start)), x.km, x.gal, x.gal > 0.01 && x.km > 0.5 ? f1(x.km / x.gal) : "--",
                    x.cost, x.runMin, x.live ? "  ← ahora" : ""));
        }
        tripsList.setText(l);
    }

    // ---- MÁS DATOS en tarjetas: número grande, nombre claro y color según el estado ----
    private static final int C_OK = GaugeView.OK, C_WARN = GaugeView.WARN, C_CRIT = GaugeView.CRIT,
            C_INFO = Color.rgb(225, 230, 236), C_OFF = Color.rgb(120, 128, 138);

    private static class Item {
        final String key, value, label; final int color;
        Item(String key, String value, String label, int color) { this.key = key; this.value = value; this.label = label; this.color = color; }
    }

    private static class Section {
        final String title; final List<Item> items = new ArrayList<>();
        Section(String t) { title = t; }
        void add(String key, String value, String label, int color) { items.add(new Item(key, value, label, color)); }
    }

    private String moreSig = "";
    private final java.util.Map<String, TextView[]> moreViews = new java.util.HashMap<>();

    private List<Section> moreModel() {
        List<Section> out = new ArrayList<>();
        // --- Vehículo ---
        Section veh = new Section("VEHÍCULO");
        double odo = prefs.lim("odo"), oil = prefs.lim("oil_next");
        if (odo > 0) {
            double now = odo + d.tripKmObd;
            veh.add("odo", String.format(Locale.US, "%,.0f km", now), "odómetro (tablero)", C_INFO);
            if (oil > 0) {
                double left = oil - now;
                veh.add("oil", left > 0 ? String.format(Locale.US, "%,.0f km", left) : "VENCIDO",
                        String.format(Locale.US, "faltan para el aceite · próximo %,.0f", oil),
                        left <= 0 ? C_CRIT : left < 500 ? C_WARN : C_OK);
            }
        } else veh.add("odo", "--", "odómetro: esperando Flota Pro", C_OFF);
        veh.add("gps", String.format(Locale.US, "+%.1f %%", (d.speedFactor - 1) * 100), "velocímetro marca de menos (GPS)", C_INFO);
        out.add(veh);

        if (!d.ecuUp) {
            Section off = new Section("MOTOR");
            off.add("off", "--", "pon el contacto en ON para ver los datos", C_OFF);
            out.add(off);
        } else {
            // --- Motor ---
            Section mot = new Section("MOTOR");
            Double rpm = d.get("rpm"), cool = d.get("coolant"), load = d.get("load"), sr = d.speedReal();
            if (rpm != null) mot.add("rpm", String.format(Locale.US, "%,.0f", rpm), "rpm", rpm > prefs.lim("rpm_max") ? C_WARN : C_INFO);
            if (cool != null) mot.add("cool", LogWriter.fmt(cool, 0) + " °C", "temperatura del motor",
                    cool >= prefs.lim("cool_crit") ? C_CRIT : cool >= prefs.lim("cool_warn") ? C_WARN : cool < 60 ? C_INFO : C_OK);
            if (load != null) mot.add("load", LogWriter.fmt(load, 0) + " %", "carga del motor", C_INFO);
            if (sr != null) mot.add("spd", LogWriter.fmt(sr, 0) + " km/h", "velocidad real · tablero " + LogWriter.fmt(d.get("speed"), 0), C_INFO);
            Double dm = d.get("distmil");
            if (dm != null) mot.add("distmil", LogWriter.fmt(dm, 0) + " km", "andados con check engine", dm > 0 ? C_WARN : C_OK);
            out.add(mot);

            // --- Turbo y aire ---
            Section air = new Section("TURBO Y AIRE");
            Double b = d.boostBar(), iat = d.get("iat"), maf = d.get("maf");
            Double ped = d.get("n_pedal") != null ? d.get("n_pedal") : d.get("throttle");
            if (b != null) air.add("boost", LogWriter.fmt(b, 2) + " bar", "presión del turbo", b > prefs.lim("boost_max") ? C_WARN : C_OK);
            if (iat != null) air.add("iat", LogWriter.fmt(iat, 0) + " °C", "aire de admisión", iat > prefs.lim("iat_max") ? C_WARN : C_OK);
            if (maf != null) air.add("maf", LogWriter.fmt(maf, 1) + " g/s", "aire que entra (MAF)", C_INFO);
            if (ped != null) air.add("ped", LogWriter.fmt(ped, 0) + " %", "pedal del acelerador", C_INFO);
            if (!air.items.isEmpty()) out.add(air);

            // --- Inyección y combustible ---
            Section inj = new Section("INYECCIÓN Y COMBUSTIBLE");
            Double rail = d.get("rail"), tf = d.get("n_tfuel");
            if (rail != null) inj.add("rail", String.format(Locale.US, "%,.0f bar", rail), "presión del riel", C_INFO);
            inj.add("galh", LogWriter.fmt(d.galPerHour(), 2) + " gal/h", "consumo ahora", C_INFO);
            if (tf != null) inj.add("tfuel", LogWriter.fmt(tf, 0) + " °C", "temp. del combustible", C_INFO);
            for (int i = 1; i <= 4; i++) {
                Double c = d.get("n_inj" + i);
                if (c == null) continue;
                inj.add("inj" + i, String.format(Locale.US, "%+.1f %%", c), "corrección inyector " + i,
                        Math.abs(c) >= 8 ? C_CRIT : Math.abs(c) >= 5 ? C_WARN : C_OK);
            }
            out.add(inj);
        }

        // --- Eléctrico y estado ---
        Section st = new Section("ELÉCTRICO Y ESTADO");
        Double v = d.volts();
        if (v != null && !v.isNaN()) {
            st.add("volt", LogWriter.fmt(v, 1) + " V", d.engineRunning() ? "voltaje (carga del alternador)" : "batería",
                    levelFor("volt", "volth"));
        }
        st.add("mil", d.mil == null ? "--" : d.mil ? "ENCENDIDO" : "apagado",
                "check engine" + (d.dtcCount > 0 ? " · " + d.dtcCount + " código(s)" : ""),
                d.mil == null ? C_OFF : d.mil ? C_CRIT : C_OK);
        int pend = DriveUploader.pending(this);
        st.add("drive", !DriveUploader.configured(this) ? "sin config." : pend == 0 ? "al día" : pend + " en cola",
                "subida al Drive", !DriveUploader.configured(this) ? C_OFF : pend == 0 ? C_OK : C_WARN);
        if (d.gpsFresh()) st.add("gpsv", LogWriter.fmt(d.gpsKmh, 0) + " km/h",
                String.format(Locale.US, "GPS · altura %.0f m", d.alt), C_INFO);
        st.add("elm", d.linkUp ? "conectado" : "sin conexión", d.elmVersion.isEmpty() ? "Veepeak" : "Veepeak · " + d.elmVersion,
                d.linkUp ? C_OK : C_OFF);
        out.add(st);
        return out;
    }

    private void refreshMore() {
        if (moreBox == null) return;
        List<Section> model = moreModel();
        StringBuilder sig = new StringBuilder();
        for (Section sec : model) { sig.append('|').append(sec.title); for (Item it : sec.items) sig.append(',').append(it.key); }
        if (!sig.toString().equals(moreSig)) {             // cambió qué datos hay: se arma de nuevo
            moreSig = sig.toString();
            moreBox.removeAllViews();
            moreViews.clear();
            for (Section sec : model) moreBox.addView(moreCard(sec));
        }
        for (Section sec : model) for (Item it : sec.items) {
            TextView[] tv = moreViews.get(it.key);
            if (tv == null) continue;
            tv[0].setText(it.value);
            tv[0].setTextColor(it.color);
            tv[1].setText(it.label);
        }
    }

    private View moreCard(Section sec) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.rgb(22, 26, 32));
        g.setCornerRadius(dp(14));
        g.setStroke(dp(1), Color.rgb(44, 52, 62));
        card.setBackground(g);
        card.setPadding(dp(14), dp(8), dp(14), dp(10));
        TextView t = text(sec.title, 15, Color.rgb(120, 170, 220));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.08f);
        card.addView(t);
        final int perRow = 4;
        LinearLayout row = null;
        for (int i = 0; i < sec.items.size(); i++) {
            if (i % perRow == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                card.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            Item it = sec.items.get(i);
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setPadding(0, dp(6), dp(8), dp(4));
            TextView val = text(it.value, 30, it.color);
            val.setTypeface(Typeface.DEFAULT_BOLD);
            val.setSingleLine(true);
            TextView lab = text(it.label, 14, Color.rgb(150, 158, 168));
            lab.setMaxLines(2);
            tile.addView(val);
            tile.addView(lab);
            row.addView(tile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            moreViews.put(it.key, new TextView[]{val, lab});
        }
        // completa la última fila para que las columnas queden alineadas
        int rest = sec.items.size() % perRow;
        if (rest != 0 && row != null) for (int i = rest; i < perRow; i++)
            row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(4));
        card.setLayoutParams(lp);
        return card;
    }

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
                .setTitle("Toca uno para compartir")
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
        box.addView(cbAuto); box.addView(cbSound); box.addView(cbLog);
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
