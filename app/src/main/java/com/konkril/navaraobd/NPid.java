package com.konkril.navaraobd;

/**
 * Datos propios de Nissan (servicio 22 de la ECU del motor, 7E0) descifrados con el
 * estudio del 11/12/2026 en la NP300 YD25DDTi. "seguro" = coincidencia casi perfecta
 * con un sensor conocido; lo demás es probable y se sigue verificando con más viajes.
 */
public class NPid {
    public final String id, key, label, unit;
    public final int bytes, decimals;
    public final boolean seguro;
    public final Pid.Formula f;

    NPid(String id, String key, String label, String unit, int bytes, int decimals, boolean seguro, Pid.Formula f) {
        this.id = id; this.key = key; this.label = label; this.unit = unit;
        this.bytes = bytes; this.decimals = decimals; this.seguro = seguro; this.f = f;
    }

    static int w(int[] d) { return d[0] * 256 + d[1]; }

    public static final NPid[] ALL = {
        // r = 0.99 contra el voltaje; mide ~0.6 V más que el adaptador (caída en el cable del OBD)
        new NPid("1105", "n_volt",   "Voltaje medido por la computadora", "V",   1, 2, true,  d -> d[0] * 0.08),
        // r = 1.00 contra la temperatura del motor
        new NPid("1101", "n_cool",   "Temp. motor (Nissan)",              "°C",  1, 0, true,  d -> d[0] - 40),
        // voltaje del sensor 1 del pedal: ~1.0 V suelto, sube al pisar
        new NPid("126C", "n_pedal_mv","Pedal: sensor 1",                  "mV",  2, 0, true,  d -> w(d)),
        new NPid("126C", "n_pedal",  "Pedal acelerador (aprox.)",         "%",   2, 0, true,  d -> Math.max(0, Math.min(100, (w(d) - 1000) / 33.0))),
        // presión del turbo con más resolución (0.1 kPa)
        new NPid("125A", "n_boost",  "Turbo (Nissan, fino)",              "kPa", 2, 1, true,  d -> w(d) / 10.0),
        // probables
        new NPid("1212", "n_qinj",   "Cantidad de inyección (prob.)",     "",    2, 2, false, d -> w(d) / 100.0),
        new NPid("1258", "n_egr1",   "EGR / válvula (prob.)",             "",    2, 0, false, d -> w(d)),
        new NPid("1278", "n_egr2",   "Válvula 2 (prob.)",                 "",    2, 0, false, d -> w(d)),
        new NPid("1108", "n_tfuel",  "Temp. combustible (prob.)",         "°C",  1, 0, false, d -> d[0] - 40),
        new NPid("1241", "n_inj1",   "Corrección inyector 1 (prob.)",     "%",   2, 1, false, d -> (w(d) - 1000) / 10.0),
        new NPid("1242", "n_inj2",   "Corrección inyector 2 (prob.)",     "%",   2, 1, false, d -> (w(d) - 1000) / 10.0),
        new NPid("1243", "n_inj3",   "Corrección inyector 3 (prob.)",     "%",   2, 1, false, d -> (w(d) - 1000) / 10.0),
        new NPid("1244", "n_inj4",   "Corrección inyector 4 (prob.)",     "%",   2, 1, false, d -> (w(d) - 1000) / 10.0),
    };
}
