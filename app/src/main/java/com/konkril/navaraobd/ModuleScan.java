package com.konkril.navaraobd;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Busca los otros módulos de la camioneta (bolsa de aire, tablero, ABS, carrocería) en el bus CAN
 * usando las direcciones de Nissan (petición 0x7xx, respuesta 0x7xx + 0x20) y les pide sus códigos.
 * Solo lectura: sesión normal, lectura de códigos e identificación. No borra nada.
 */
public class ModuleScan {
    public static class Dtc {
        public final String code, state;
        Dtc(String code, String state) { this.code = code; this.state = state; }
    }

    public static class Module {
        public int req, resp;
        public String name, raw = "";
        public final List<Dtc> dtcs = new ArrayList<>();
        public boolean dtcRead;
    }

    public interface Progress { void at(int pct); }

    public static String guessName(int req) {
        switch (req) {
            case 0x740: return "Frenos ABS / control de estabilidad";
            case 0x743: return "Tablero (cuadro de instrumentos)";
            case 0x745: return "Carrocería (BCM)";
            case 0x752: return "Bolsas de aire (SRS)";
            case 0x797: return "Caja de fusibles inteligente (IPDM)";
            case 0x74D: return "Dirección / sensor de ángulo";
            case 0x70E: return "Llave inteligente";
            default:    return String.format(Locale.US, "Módulo 0x%03X", req);
        }
    }

    public static List<Module> scan(Elm327 elm, Progress pr, StringBuilder log) throws IOException {
        List<Module> found = new ArrayList<>();
        elm.raw("ATH0", 1000);
        elm.raw("ATST19", 1000);              // espera corta (100 ms) para recorrer rápido
        elm.raw("ATFCSD300000", 1000);
        elm.raw("ATFCSM1", 1000);
        try {
            int from = 0x700, to = 0x7BF;
            for (int req = from; req <= to; req++) {
                if ((req - from) % 8 == 0 && pr != null) pr.at((req - from) * 100 / (to - from + 1));
                int resp = req + 0x20;
                String h = String.format(Locale.US, "%03X", req), r = String.format(Locale.US, "%03X", resp);
                elm.raw("ATSH" + h, 800);
                elm.raw("ATFCSH" + h, 800);
                elm.raw("ATCRA" + r, 800);
                String hit = answer(elm.raw("1081", 600));
                if (hit == null) hit = answer(elm.raw("1001", 600));
                if (hit == null) continue;
                Module m = new Module();
                m.req = req; m.resp = resp; m.name = guessName(req);
                log.append(String.format(Locale.US, "\n== %s (pide %s / responde %s) ==\n  sesión → %s\n", m.name, h, r, hit));
                elm.raw("ATST32", 800);         // en un módulo vivo se le da más tiempo
                readDtcs(elm, m, log);
                for (String c : new String[]{"1A80", "1A81", "22F190", "22F18C", "2101"}) {
                    String a = answer(elm.raw(c, 1500));
                    if (a != null) log.append("  ").append(c).append(" → ").append(a).append('\n');
                }
                elm.raw("ATST19", 800);
                found.add(m);
            }
        } finally {
            elm.raw("ATCRA", 800);
            elm.raw("ATFCSM0", 800);
            elm.raw("ATST32", 800);
            elm.raw("ATSH7E0", 800);
        }
        return found;
    }

    static void readDtcs(Elm327 elm, Module m, StringBuilder log) throws IOException {
        // UDS: 19 02 FF → 59 02 mask [3 bytes código + estado]...
        String a = answer(elm.raw("1902FF", 2000));
        if (a != null && a.startsWith("5902")) {
            m.dtcRead = true;
            log.append("  1902FF → ").append(a).append('\n');
            String d = a.substring(6);
            for (int i = 0; i + 8 <= d.length(); i += 8) {
                int st = Integer.parseInt(d.substring(i + 6, i + 8), 16);
                if (st == 0) continue;
                String code = Elm327.decodeDtc(d.substring(i, i + 4)) + "-" + d.substring(i + 4, i + 6);
                m.dtcs.add(new Dtc(code, state(st)));
            }
            return;
        }
        // KWP2000 (Nissan): 18 02 FF 00 → 58 NN [2 bytes código + estado]... ; 17 FF 00 → 57 ...
        for (String cmd : new String[]{"1802FF00", "17FF00", "1800FF00"}) {
            a = answer(elm.raw(cmd, 2000));
            if (a == null) continue;
            log.append("  ").append(cmd).append(" → ").append(a).append('\n');
            String pos = Integer.toHexString(Integer.parseInt(cmd.substring(0, 2), 16) + 0x40).toUpperCase(Locale.US);
            if (!a.startsWith(pos)) continue;
            m.dtcRead = true;
            String d = a.substring(4);                // salta servicio y cantidad
            for (int i = 0; i + 6 <= d.length(); i += 6) {
                String code = d.substring(i, i + 4);
                if (code.equals("0000")) continue;
                int st = Integer.parseInt(d.substring(i + 4, i + 6), 16);
                m.dtcs.add(new Dtc(Elm327.decodeDtc(code), stateKwp(st)));
            }
            return;
        }
    }

    static String state(int st) {
        if ((st & 0x01) != 0) return "ACTIVO ahora";
        if ((st & 0x08) != 0) return "guardado";
        if ((st & 0x04) != 0) return "pendiente";
        return "historial";
    }

    static String stateKwp(int st) {
        if ((st & 0x40) != 0 || (st & 0x01) != 0) return "ACTIVO ahora";
        return "guardado";
    }

    /** Une las tramas de la respuesta; null si no hubo respuesta útil. */
    static String answer(List<String> lines) {
        StringBuilder all = new StringBuilder();
        for (String l : lines) {
            String x = l.replace(" ", "");
            if (x.isEmpty() || x.contains("NODATA") || x.contains("?") || x.contains("ERROR") || x.contains("STOPPED")
                    || x.contains("TIMEOUT") || x.contains("UNABLE") || x.startsWith("OK")) continue;
            if (x.matches("^[0-9A-F]{3}$")) continue;                 // largo de multi-trama
            if (x.matches("^[0-9A-F]:[0-9A-F]*$")) x = x.substring(2);
            if (!x.matches("^[0-9A-F]+$")) continue;
            all.append(x);
        }
        return all.length() == 0 ? null : all.toString();
    }

    /** Descripción general según la letra del código. */
    public static String describe(String code, Module m) {
        String base = code.length() > 5 ? code.substring(0, 5) : code;
        String d = DtcDb.describe(base);
        if (!d.startsWith("Sin descripción") && !d.startsWith("Código propio")) return d;
        switch (code.charAt(0)) {
            case 'B': return m.req == 0x752 ? "Falla en el sistema de bolsas de aire: sensor, bolsa, cinturón o cable del volante (resorte de reloj)"
                                            : "Falla de carrocería (luces, puertas, tablero, accesorios)";
            case 'C': return "Falla de chasis: frenos ABS, sensores de rueda o estabilidad";
            case 'U': return "Falla de comunicación entre módulos (cables o conectores del bus CAN)";
            default:  return "Código de " + m.name;
        }
    }
}
