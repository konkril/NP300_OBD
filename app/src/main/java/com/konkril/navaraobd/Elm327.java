package com.konkril.navaraobd;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Protocolo ELM327 sobre BleLink. */
public class Elm327 {
    private final BleLink link;
    public String version = "";
    public String protocol = "";
    public boolean can = true;

    public Elm327(BleLink link) { this.link = link; }

    public void init() throws IOException {
        String z = link.send("ATZ", 3000);
        String zz = clean(z).replace("\n", " ").trim();
        int e = zz.indexOf("ELM");
        version = e >= 0 ? zz.substring(e).trim() : zz.replaceAll("[^A-Z0-9 .]", "").trim();
        BleLink.sleep(300);
        link.send("ATE0", 1500);
        link.send("ATL0", 1500);
        link.send("ATS0", 1500);
        link.send("ATH0", 1500);
        link.send("ATAT1", 1500);
        link.send("ATSP0", 1500);
    }

    /** Intenta hablar con la ECU. true si respondió (contacto en ON). */
    public boolean probeEcu() throws IOException {
        String r = link.send("0100", 9000);
        boolean ok = clean(r).contains("4100");
        if (ok) {
            String dp = clean(link.send("ATDPN", 1500)).trim();
            protocol = protocolName(dp);
            String c = dp.startsWith("A") ? dp.substring(1) : dp;
            can = c.startsWith("6") || c.startsWith("7") || c.startsWith("8") || c.startsWith("9");
        }
        return ok;
    }

    /** Lee la tabla de PIDs soportados 0100/0120/0140/0160. */
    public boolean[] supported() throws IOException {
        boolean[] s = new boolean[0x100];
        for (int base = 0; base <= 0x60; base += 0x20) {
            if (base > 0 && !s[base]) break;
            int[] d = query(base);
            if (d == null || d.length < 4) break;
            for (int i = 0; i < 32; i++) {
                int byteIdx = i / 8, bit = 7 - (i % 8);
                if (((d[byteIdx] >> bit) & 1) == 1) s[base + 1 + i] = true;
            }
        }
        return s;
    }

    /** Consulta modo 01. Devuelve los bytes de datos o null si no hay respuesta. */
    public int[] query(int pid) throws IOException {
        String cmd = String.format(Locale.US, "01%02X", pid) + (can ? "1" : "");
        String r = link.send(cmd, 1500);
        String want = String.format(Locale.US, "41%02X", pid);
        for (String line : lines(r)) {
            String l = line.replace(" ", "");
            int i = l.indexOf(want);
            if (i >= 0) return hexBytes(l.substring(i + 4));
        }
        return null;
    }

    /** Respuesta cruda en líneas (para el explorador). */
    public List<String> raw(String cmd, long timeoutMs) throws IOException {
        return lines(link.send(cmd, timeoutMs));
    }

    /** Servicio 22 (Nissan). Devuelve los bytes de datos o null. */
    public int[] query22(String id) throws IOException {
        String want = "62" + id;
        for (String l : lines(link.send("22" + id, 800))) {
            String x = l.replace(" ", "");
            int i = x.indexOf(want);
            if (i >= 0) return hexBytes(x.substring(i + 6));
        }
        return null;
    }

    public double batteryVolts() throws IOException {
        String r = clean(link.send("ATRV", 1500)).trim().replace("V", "").replace("v", "");
        try { return Double.parseDouble(r.split("\\s+")[0]); } catch (Exception e) { return Double.NaN; }
    }

    /** Modo 03 (guardados), 07 (pendientes) o 0A (permanentes). */
    public List<String> readDtcs(String mode) throws IOException {
        String r = link.send(mode, 6000);
        String prefix = String.format(Locale.US, "%02X", Integer.parseInt(mode, 16) + 0x40);
        List<String> msgs = new ArrayList<>();
        StringBuilder multi = null;
        for (String line : lines(r)) {
            String l = line.replace(" ", "");
            if (l.matches("^[0-9A-F]{3}$")) { multi = null; continue; }      // longitud multi-trama
            if (l.matches("^[0-9A-F]:[0-9A-F]*$")) {
                String part = l.substring(2);
                if (l.charAt(0) == '0' || multi == null) { multi = new StringBuilder(); msgs.add(""); }
                multi.append(part);
                msgs.set(msgs.size() - 1, multi.toString());
                continue;
            }
            if (l.matches("^[0-9A-F]+$")) msgs.add(l);
        }
        List<String> out = new ArrayList<>();
        for (String m : msgs) {
            if (!m.startsWith(prefix)) continue;
            String data = m.substring(2);
            if (can && data.length() >= 2) data = data.substring(2);         // byte de cantidad en CAN
            for (int i = 0; i + 4 <= data.length(); i += 4) {
                String code = data.substring(i, i + 4);
                if (code.equals("0000")) continue;
                String dtc = decodeDtc(code);
                if (!out.contains(dtc)) out.add(dtc);
            }
        }
        return out;
    }

    public boolean clearDtcs() throws IOException {
        String r = clean(link.send("04", 6000));
        return r.contains("44");
    }

    static String decodeDtc(String hex4) {
        int b0 = Integer.parseInt(hex4.substring(0, 2), 16);
        char sys = "PCBU".charAt(b0 >> 6);
        int d1 = (b0 >> 4) & 3;
        return sys + Integer.toString(d1) + Integer.toHexString(b0 & 0xF).toUpperCase(Locale.US) + hex4.substring(2).toUpperCase(Locale.US);
    }

    static List<String> lines(String raw) {
        List<String> out = new ArrayList<>();
        for (String l : clean(raw).split("\n")) {
            l = l.trim();
            if (l.isEmpty() || l.startsWith("SEARCHING") || l.startsWith("BUS INIT")) continue;
            out.add(l);
        }
        return out;
    }

    static String clean(String raw) {
        if (raw == null) return "";
        return raw.replace("\r", "\n").replace("\u0000", "").toUpperCase(Locale.US);
    }

    static int[] hexBytes(String hex) {
        int n = hex.length() / 2;
        int[] out = new int[n];
        try {
            for (int i = 0; i < n; i++) out[i] = Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        } catch (NumberFormatException e) { return null; }
        return out;
    }

    static String protocolName(String dpn) {
        String c = dpn.startsWith("A") ? dpn.substring(1) : dpn;
        switch (c) {
            case "1": return "SAE J1850 PWM";
            case "2": return "SAE J1850 VPW";
            case "3": return "ISO 9141-2";
            case "4": return "KWP2000 5-baud";
            case "5": return "KWP2000 rápido";
            case "6": return "CAN 11bit 500k";
            case "7": return "CAN 29bit 500k";
            case "8": return "CAN 11bit 250k";
            case "9": return "CAN 29bit 250k";
            default:  return "Protocolo " + dpn;
        }
    }
}
