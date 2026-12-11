package com.konkril.navaraobd;

import android.content.Context;
import android.content.SharedPreferences;

/** Ajustes y umbrales de alertas (editables desde la app). */
public class Prefs {
    private final SharedPreferences p;

    public Prefs(Context c) { p = c.getApplicationContext().getSharedPreferences("navara_obd", Context.MODE_PRIVATE); }

    public String deviceAddr() { return p.getString("dev_addr", ""); }
    public String deviceName() { return p.getString("dev_name", ""); }
    public void setDevice(String addr, String name) { p.edit().putString("dev_addr", addr).putString("dev_name", name).apply(); }

    public boolean autoStart() { return p.getBoolean("auto_start", true); }
    public boolean sound()     { return p.getBoolean("sound", true); }
    public boolean logging()   { return p.getBoolean("logging", true); }
    public void setBool(String k, boolean v) { p.edit().putBoolean(k, v).apply(); }

    /** Umbrales: clave, etiqueta, valor por defecto. */
    public static final String[][] LIMITS = {
        {"cool_warn",  "Refrigerante: aviso (°C)",               "103"},
        {"cool_crit",  "Refrigerante: peligro (°C)",             "108"},
        {"volt_run_lo","Voltaje mínimo con motor encendido (V)", "12.8"},
        {"volt_hi",    "Voltaje máximo (V)",                     "15.0"},
        {"volt_off_lo","Batería baja con motor apagado (V)",     "12.0"},
        {"rpm_max",    "RPM máximas",                            "4200"},
        {"boost_max",  "Turbo máximo (bar)",                     "1.40"},
        {"iat_max",    "Aire de admisión máximo (°C)",           "65"},
        {"oil_max",    "Aceite máximo (°C)",                     "125"},
        {"speed_max",  "Velocidad máxima (km/h, 0 = sin aviso)", "0"},
        {"fuel_cal",   "Consumo: factor de calibración (1.0 = de fábrica)", "1.0"},
        {"fuel_price", "Precio del gasoil (RD$ por galón, 0 = no mostrar)", "322"},
        {"odo",        "Odómetro actual (km) · la app le suma cada viaje · 0 = no usar", "0"},
    };

    public double lim(String key) {
        for (String[] l : LIMITS) if (l[0].equals(key)) {
            try { return Double.parseDouble(p.getString(key, l[2])); } catch (Exception e) { return Double.parseDouble(l[2]); }
        }
        return 0;
    }

    /** URL del script de Google Drive (vacío = la que viene compilada). */
    public String driveUrl() { return p.getString("drive_url", "").trim(); }
    public void setDriveUrl(String u) { p.edit().putString("drive_url", u == null ? "" : u.trim()).apply(); }

    public String limRaw(String key, String def) { return p.getString(key, def); }
    public void setLim(String key, String v) { p.edit().putString(key, v).apply(); }
}
