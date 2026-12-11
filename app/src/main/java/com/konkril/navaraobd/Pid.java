package com.konkril.navaraobd;

/** Un parámetro OBD-II modo 01 con su fórmula SAE J1979. */
public class Pid {
    public interface Formula { double calc(int[] d); }

    public final int pid;
    public final String key, label, unit;
    public final int bytes;
    public final boolean fast;     // se lee en cada ciclo (true) o en rotación lenta (false)
    public final int decimals;
    public final Formula f;

    public Pid(int pid, String key, String label, String unit, int bytes, boolean fast, int decimals, Formula f) {
        this.pid = pid; this.key = key; this.label = label; this.unit = unit;
        this.bytes = bytes; this.fast = fast; this.decimals = decimals; this.f = f;
    }

    static int w(int[] d) { return d[0] * 256 + d[1]; }

    /** Todos los PIDs que interesan en la YD25DDTi. Solo se consultan los que la ECU declare soportados. */
    public static final Pid[] ALL = {
        // ---- rápidos ----
        new Pid(0x0C, "rpm",      "RPM",                       "rpm",  2, true,  0, d -> w(d) / 4.0),
        new Pid(0x0D, "speed",    "Velocidad",                 "km/h", 1, true,  0, d -> d[0]),
        new Pid(0x0B, "map",      "Presión admisión (MAP)",    "kPa",  1, true,  0, d -> d[0]),
        new Pid(0x04, "load",     "Carga del motor",           "%",    1, true,  0, d -> d[0] * 100.0 / 255),
        new Pid(0x11, "throttle", "Mariposa / acelerador",     "%",    1, true,  0, d -> d[0] * 100.0 / 255),
        new Pid(0x49, "pedal",    "Pedal acelerador",          "%",    1, true,  0, d -> d[0] * 100.0 / 255),
        new Pid(0x10, "maf",      "Flujo de aire (MAF)",       "g/s",  2, true,  1, d -> w(d) / 100.0),
        new Pid(0x23, "rail",     "Presión riel combustible",  "bar",  2, true,  0, d -> w(d) / 10.0),
        new Pid(0x5E, "fuelrate", "Consumo instantáneo",       "L/h",  2, true,  1, d -> w(d) / 20.0),
        // ---- lentos ----
        new Pid(0x05, "coolant",  "Temp. refrigerante",        "°C",   1, false, 0, d -> d[0] - 40),
        new Pid(0x0F, "iat",      "Temp. aire admisión",       "°C",   1, false, 0, d -> d[0] - 40),
        new Pid(0x5C, "oil",      "Temp. aceite",              "°C",   1, false, 0, d -> d[0] - 40),
        new Pid(0x46, "ambient",  "Temp. ambiente",            "°C",   1, false, 0, d -> d[0] - 40),
        new Pid(0x33, "baro",     "Presión atmosférica",       "kPa",  1, false, 0, d -> d[0]),
        new Pid(0x42, "ecuvolt",  "Voltaje según ECU",         "V",    2, false, 2, d -> w(d) / 1000.0),
        new Pid(0x2F, "fuel",     "Nivel de combustible",      "%",    1, false, 0, d -> d[0] * 100.0 / 255),
        new Pid(0x2C, "egrcmd",   "EGR comandada",             "%",    1, false, 0, d -> d[0] * 100.0 / 255),
        new Pid(0x2D, "egrerr",   "Error EGR",                 "%",    1, false, 1, d -> d[0] * 100.0 / 128 - 100),
        new Pid(0x5D, "injtime",  "Avance de inyección",       "°",    2, false, 1, d -> w(d) / 128.0 - 210),
        new Pid(0x0E, "timing",   "Avance de encendido",       "°",    1, false, 1, d -> d[0] / 2.0 - 64),
        new Pid(0x1F, "runtime",  "Tiempo motor encendido",    "min",  2, false, 1, d -> w(d) / 60.0),
        new Pid(0x21, "distmil",  "Km con check engine",       "km",   2, false, 0, d -> w(d)),
        new Pid(0x31, "distclr",  "Km desde borrar códigos",   "km",   2, false, 0, d -> w(d)),
        new Pid(0x4D, "timemil",  "Minutos con check engine",  "min",  2, false, 0, d -> w(d)),
    };

    public static Pid byKey(String k) {
        for (Pid p : ALL) if (p.key.equals(k)) return p;
        return null;
    }
}
