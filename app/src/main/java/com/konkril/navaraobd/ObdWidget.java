package com.konkril.navaraobd;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.widget.RemoteViews;

import java.util.Locale;

/** Widget para el escritorio / Car Launcher: lo esencial + alerta. */
public class ObdWidget extends AppWidgetProvider {

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        push(c, ObdData.I);
        if (new Prefs(c).autoStart() && !ObdService.isRunning()) ObdService.start(c);
    }

    public static void push(Context c, ObdData d) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        ComponentName cn = new ComponentName(c, ObdWidget.class);
        int[] ids = m.getAppWidgetIds(cn);
        if (ids == null || ids.length == 0) return;

        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget_obd);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        rv.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));

        String st = d.ecuUp ? "● En línea" : (d.linkUp ? "● Veepeak OK · contacto apagado" : "○ " + d.status);
        rv.setTextViewText(R.id.w_status, st);
        rv.setTextColor(R.id.w_status, d.ecuUp ? Color.rgb(46, 204, 113) : Color.rgb(176, 184, 192));

        rv.setTextViewText(R.id.w_rpm, val(d.get("rpm"), 0) + "\nRPM");
        rv.setTextViewText(R.id.w_speed, val(d.get("speed"), 0) + "\nkm/h");
        rv.setTextViewText(R.id.w_temp, val(d.get("coolant"), 0) + "\n°C motor");
        rv.setTextViewText(R.id.w_volt, val(d.volts(), 1) + "\nvoltios");
        rv.setTextViewText(R.id.w_boost, val(d.boostBar(), 2) + "\nturbo bar");

        boolean crit = false;
        for (AlertEngine.Alert a : d.alerts) if (a.level == AlertEngine.CRIT) crit = true;
        if (d.alerts.isEmpty()) {
            rv.setTextViewText(R.id.w_alert, d.ecuUp ? "✓ Todo normal" : "");
            rv.setTextColor(R.id.w_alert, Color.rgb(46, 204, 113));
            rv.setInt(R.id.w_root, "setBackgroundResource", R.drawable.widget_bg);
        } else {
            String t = "⚠ " + d.alerts.get(0).text + (d.alerts.size() > 1 ? "  (+" + (d.alerts.size() - 1) + ")" : "");
            rv.setTextViewText(R.id.w_alert, t);
            rv.setTextColor(R.id.w_alert, crit ? Color.WHITE : Color.rgb(255, 196, 0));
            rv.setInt(R.id.w_root, "setBackgroundResource", crit ? R.drawable.widget_bg_alert : R.drawable.widget_bg);
        }
        m.updateAppWidget(cn, rv);
    }

    static String val(Double v, int dec) {
        if (v == null || v.isNaN()) return "--";
        return String.format(Locale.US, "%." + dec + "f", v);
    }
}
