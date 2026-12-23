package com.konkril.navaraobd;

import android.content.Context;
import android.content.SharedPreferences;

/** Ajustes y umbrales de alertas (editables desde la app). */
public class Prefs {
    private final SharedPreferences p;

    public Prefs(Context c) {
        p = c.getApplicationContext().getSharedPreferences("navara_obd", Context.MODE_PRIVATE);
        // v1.5: calibración del consumo con tus cargas reales (39 km/gal feb-may) y gomas 265/70R17
        if (p.getInt("cfg_v", 0) < 15) {
            p.edit().putString("fuel_cal", "1.29").putFloat("speed_factor", 1.10f).putInt("cfg_v", 15).apply();
        }
    }

    /** Factor de velocidad real (GPS) / velocidad de la computadora. Se ajusta solo en carretera. */
    public double speedFactor() { return p.getFloat("speed_factor", 1.10f); }
    public void setSpeedFactor(double f) { p.edit().putFloat("speed_factor", (float) f).apply(); }

    /** Galones "crudos" (sin calibrar) estimados desde el último llenado, y galones calibrados. */
    public double fillRawGal() { return p.getFloat("fill_raw_gal", 0f); }
    public double fillKm() { return p.getFloat("fill_km", 0f); }
    public long fillTime() { return p.getLong("fill_time", 0); }
    public void setFillProgress(double rawGal, double km) {
        p.edit().putFloat("fill_raw_gal", (float) rawGal).putFloat("fill_km", (float) km).apply();
    }
    public void resetFill() {
        p.edit().putFloat("fill_raw_gal", 0f).putFloat("fill_km", 0f).putLong("fill_time", System.currentTimeMillis()).apply();
    }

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
        {"volt_run_lo","Voltaje mínimo con motor encendido (V)", "13.2"},
        {"volt_hi",    "Voltaje máximo (V)",                     "15.0"},
        {"volt_off_lo","Batería baja con motor apagado (V)",     "12.0"},
        {"rpm_max",    "RPM máximas",                            "4200"},
        {"boost_max",  "Turbo máximo (bar)",                     "1.40"},
        {"iat_max",    "Aire de admisión máximo (°C)",           "65"},
        {"oil_max",    "Aceite máximo (°C)",                     "125"},
        {"speed_max",  "Velocidad máxima (km/h, 0 = sin aviso)", "0"},
        {"fuel_cal",   "Consumo: factor de calibración (se ajusta solo al llenar el tanque)", "1.29"},
        {"tank_gal",   "Capacidad del tanque (galones)", "21.1"},
        {"fuel_price", "Precio del gasoil (RD$ por galón, 0 = no mostrar)", "322"},
        {"oil_next",   "Próximo cambio de aceite (km) · se toma solo de Flota Pro", "248600"},
        {"odo",        "Odómetro actual (km) · la app le suma cada viaje · 0 = no usar", "0"},
    };

    public double lim(String key) {
        for (String[] l : LIMITS) if (l[0].equals(key)) {
            try { return Double.parseDouble(p.getString(key, l[2])); } catch (Exception e) { return Double.parseDouble(l[2]); }
        }
        return 0;
    }

    /** IDs del servicio 22 de Nissan que respondieron en la exploración (hex de 4 dígitos). */
    /** IDs que respondieron en la primera exploración de la NP300 (11/12/2026), por si no se ha explorado en esta versión. */
    static final String[] KNOWN_IDS = {
            "1101", "1102", "1104", "1105", "1106", "1108", "110D", "110F", "1113", "1116", "1117", "111B",
            "111C", "111E", "1126", "1130", "1131", "1132", "1133", "1135", "1136", "1137", "1141", "1142",
            "1148", "1149", "114A", "114B", "114C", "114D", "114E", "114F", "1150", "1151", "1152", "1153",
            "1154", "1155", "1156", "1157", "1158", "1159", "115A", "115B", "115C", "115D", "115E", "115F",
            "1161", "1162", "1163", "1164", "1165", "1166", "1167", "1168", "1169", "116A", "116B", "116C",
            "116D", "116E", "116F", "1170", "1171", "1172", "1173", "1174", "1175", "1176", "1201", "1205",
            "1207", "120A", "120B", "120C", "120E", "1212", "1213", "1214", "1215", "1216", "1217", "1218",
            "1219", "121C", "121D", "121E", "121F", "1221", "1222", "1223", "1224", "1225", "1226", "1227",
            "1228", "1229", "122A", "122B", "122C", "122D", "122E", "122F", "1230", "1231", "1232", "1233",
            "1234", "1235", "1236", "1237", "1238", "1239", "1241", "1242", "1243", "1244", "1250", "1251",
            "1252", "1253", "1254", "1255", "1256", "1257", "1258", "1259", "125A", "125B", "125C", "125D",
            "125E", "125F", "1261", "1262", "1263", "1264", "1265", "1266", "1267", "1268", "1269", "126A",
            "126B", "126C", "126D", "126E", "126F", "1270", "1271", "1272", "1273", "1274", "1275", "1276",
            "1277", "1278", "1279", "127A", "127B", "127C", "127D", "127E", "127F", "1281", "1282", "1283",
            "1284", "1285", "1286", "1287", "1288", "1289", "128A", "128B", "128C", "128D"
    };

    public java.util.List<String> studyIds() {
        java.util.Set<String> def = new java.util.HashSet<>(java.util.Arrays.asList(KNOWN_IDS));
        java.util.List<String> l = new java.util.ArrayList<>(p.getStringSet("study_ids", def));
        java.util.Collections.sort(l);
        return l;
    }
    public void setStudyIds(java.util.Collection<String> ids) { p.edit().putStringSet("study_ids", new java.util.HashSet<>(ids)).apply(); }
    public boolean study() { return p.getBoolean("study", true); }

    /** URL del script de Google Drive (vacío = la que viene compilada). */
    public String driveUrl() { return p.getString("drive_url", "").trim(); }
    public void setDriveUrl(String u) { p.edit().putString("drive_url", u == null ? "" : u.trim()).apply(); }

    public String limRaw(String key, String def) { return p.getString(key, def); }
    public void setLim(String key, String v) { p.edit().putString(key, v).apply(); }
}
