package com.konkril.navaraobd;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Evalúa los datos en vivo contra los umbrales y decide qué alertas mostrar/sonar. */
public class AlertEngine {
    public static final int WARN = 1, CRIT = 2;

    public static class Alert {
        public final String key; public final int level; public final String text;
        Alert(String key, int level, String text) { this.key = key; this.level = level; this.text = text; }
    }

    private final Map<String, Integer> streak = new HashMap<>();   // ciclos seguidos activa
    private final Map<String, Long> lastFired = new HashMap<>();   // para no repetir el sonido
    private long runningSince;                                     // cuándo arrancó el motor
    private long boostSince;                                       // desde cuándo el turbo pasa del límite

    /** Devuelve las alertas activas. En newOnes deja las que acaban de aparecer (para sonar/notificar). */
    public List<Alert> evaluate(ObdData d, Prefs p, List<Alert> newOnes) {
        List<Alert> raw = new ArrayList<>();
        Double cool = d.get("coolant");
        if (cool != null) {
            if (cool >= p.lim("cool_crit")) raw.add(new Alert("cool", CRIT, f("¡MOTOR CALIENTE %.0f°C! Orílla y apaga", cool)));
            else if (cool >= p.lim("cool_warn")) raw.add(new Alert("cool", WARN, f("Temperatura alta: %.0f°C", cool)));
        }
        long now0 = System.currentTimeMillis();
        if (d.engineRunning()) { if (runningSince == 0) runningSince = now0; } else runningSince = 0;
        Double v = d.volts();
        if (v != null && !v.isNaN()) {
            Double rr = d.get("rpm");
            if (d.engineRunning() && rr != null && rr > 650) {
                // Los primeros 45 s tras arrancar el voltaje todavía está subiendo: no alertar
                boolean warmup = now0 - runningSince < 45_000;
                if (!warmup && v < p.lim("volt_run_lo")) raw.add(new Alert("volt", WARN, f("Alternador no carga: %.1f V", v)));
            } else if (v < p.lim("volt_off_lo")) {
                raw.add(new Alert("volt", WARN, f("Batería baja: %.1f V", v)));
            }
            if (v > p.lim("volt_hi")) raw.add(new Alert("volth", WARN, f("Sobrecarga eléctrica: %.1f V", v)));
        }
        Double rpm = d.get("rpm");
        if (rpm != null && rpm > p.lim("rpm_max")) raw.add(new Alert("rpm", WARN, f("RPM muy altas: %.0f", rpm)));
        Double boost = d.boostBar();
        if (boost != null && boost > p.lim("boost_max")) {
            // Un pico de 1-2 s al hundir el pedal (rebase) es normal: solo avisa si se mantiene 3 s
            if (boostSince == 0) boostSince = now0;
            if (now0 - boostSince >= 3000) raw.add(new Alert("boost", WARN, f("Sobrepresión turbo: %.2f bar", boost)));
        } else boostSince = 0;
        Double iat = d.get("iat");
        if (iat != null && iat > p.lim("iat_max")) raw.add(new Alert("iat", WARN, f("Aire de admisión caliente: %.0f°C", iat)));
        Double oil = d.get("oil");
        if (oil != null && oil > p.lim("oil_max")) raw.add(new Alert("oil", CRIT, f("Aceite muy caliente: %.0f°C", oil)));
        Double spd = d.speedReal();
        double smax = p.lim("speed_max");
        if (spd != null && smax > 0 && spd > smax) raw.add(new Alert("speed", WARN, f("Velocidad: %.0f km/h", spd)));
        if (Boolean.TRUE.equals(d.mil)) {
            String n = d.dtcCount > 0 ? " (" + d.dtcCount + " código" + (d.dtcCount > 1 ? "s" : "") + ")" : "";
            raw.add(new Alert("mil", WARN, "Check engine encendido" + n + " · toca CÓDIGOS"));
        }

        // Debe repetirse 2 ciclos seguidos para evitar falsas alarmas por una lectura mala.
        List<Alert> out = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        long now = System.currentTimeMillis();
        for (Alert a : raw) {
            int s = streak.getOrDefault(a.key, 0) + 1;
            seen.put(a.key, s);
            boolean confirmed = s >= 2 || a.key.equals("mil");
            if (!confirmed) continue;
            out.add(a);
            Long lf = lastFired.get(a.key);
            long gap = a.level == CRIT ? 60_000 : 5 * 60_000;
            if (lf == null || now - lf > gap) {
                lastFired.put(a.key, now);
                if (newOnes != null) newOnes.add(a);
            }
        }
        streak.clear();
        streak.putAll(seen);
        // Si una alerta desaparece, al volver suena de nuevo
        lastFired.keySet().retainAll(seen.keySet());
        out.sort((a, b) -> b.level - a.level);
        return out;
    }

    static String f(String fmt, Object... a) { return String.format(Locale.US, fmt, a); }
}
