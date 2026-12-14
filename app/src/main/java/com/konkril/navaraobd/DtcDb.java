package com.konkril.navaraobd;

import java.util.HashMap;
import java.util.Map;

/** Descripciones de códigos genéricos SAE (P0xxx/P2xxx/U0xxx) más comunes en diésel. */
public class DtcDb {
    private static final Map<String, String> M = new HashMap<>();

    static void a(String c, String d) { M.put(c, d); }

    static {
        a("P0016", "Correlación cigüeñal / árbol de levas");
        a("P0045", "Actuador del turbo (VGT): circuito");
        a("P0046", "Actuador del turbo: rango/funcionamiento");
        a("P0047", "Actuador del turbo: señal baja");
        a("P0048", "Actuador del turbo: señal alta");
        a("P0069", "Correlación presión atmosférica / MAP");
        a("P0087", "Presión del riel de combustible muy baja");
        a("P0088", "Presión del riel de combustible muy alta");
        a("P0089", "Regulador de presión de combustible: funcionamiento");
        a("P0090", "Regulador de presión de combustible: circuito");
        a("P0093", "Fuga grande en sistema de combustible");
        a("P0100", "Sensor MAF: circuito");
        a("P0101", "Sensor MAF: rango/funcionamiento (sucio o fuga de aire)");
        a("P0102", "Sensor MAF: señal baja");
        a("P0103", "Sensor MAF: señal alta");
        a("P0105", "Sensor MAP/presión de turbo: circuito");
        a("P0106", "Sensor MAP: rango/funcionamiento");
        a("P0107", "Sensor MAP: señal baja");
        a("P0108", "Sensor MAP: señal alta");
        a("P0110", "Sensor temperatura de admisión: circuito");
        a("P0112", "Sensor temperatura de admisión: señal baja");
        a("P0113", "Sensor temperatura de admisión: señal alta");
        a("P0115", "Sensor temperatura refrigerante: circuito");
        a("P0116", "Sensor temperatura refrigerante: rango");
        a("P0117", "Sensor temperatura refrigerante: señal baja");
        a("P0118", "Sensor temperatura refrigerante: señal alta");
        a("P0128", "Termostato: motor no llega a temperatura");
        a("P0180", "Sensor temperatura de combustible: circuito");
        a("P0190", "Sensor presión del riel: circuito");
        a("P0191", "Sensor presión del riel: rango/funcionamiento");
        a("P0192", "Sensor presión del riel: señal baja");
        a("P0193", "Sensor presión del riel: señal alta");
        a("P0200", "Inyectores: circuito");
        a("P0201", "Inyector cilindro 1: circuito");
        a("P0202", "Inyector cilindro 2: circuito");
        a("P0203", "Inyector cilindro 3: circuito");
        a("P0204", "Inyector cilindro 4: circuito");
        a("P0217", "Motor sobrecalentado");
        a("P0219", "Exceso de RPM");
        a("P0234", "Sobrepresión del turbo");
        a("P0235", "Sensor de presión del turbo: circuito");
        a("P0237", "Sensor de presión del turbo: señal baja");
        a("P0238", "Sensor de presión del turbo: señal alta");
        a("P0299", "Baja presión del turbo (fuga, manguera o VGT pegado)");
        a("P0300", "Falla de combustión aleatoria");
        a("P0335", "Sensor posición cigüeñal: circuito");
        a("P0336", "Sensor posición cigüeñal: rango");
        a("P0340", "Sensor posición árbol de levas: circuito");
        a("P0380", "Bujías de precalentamiento: circuito");
        a("P0381", "Testigo de precalentamiento: circuito");
        a("P0400", "EGR: flujo");
        a("P0401", "EGR: flujo insuficiente (carbón)");
        a("P0402", "EGR: flujo excesivo");
        a("P0403", "EGR: circuito de control");
        a("P0404", "EGR: rango/funcionamiento");
        a("P0405", "Sensor posición EGR: señal baja");
        a("P0406", "Sensor posición EGR: señal alta");
        a("P0480", "Ventilador de enfriamiento: circuito");
        a("P0500", "Sensor de velocidad del vehículo");
        a("P0501", "Sensor de velocidad: rango");
        a("P0504", "Interruptor de freno: correlación");
        a("P0560", "Voltaje del sistema");
        a("P0562", "Voltaje del sistema bajo");
        a("P0563", "Voltaje del sistema alto");
        a("P0571", "Interruptor de freno: circuito");
        a("P0600", "Comunicación serie de la ECU");
        a("P0605", "Memoria interna de la ECU");
        a("P0606", "Procesador de la ECU");
        a("P0611", "Módulo de control de inyectores");
        a("P0627", "Bomba de combustible: circuito");
        a("P0670", "Módulo de precalentamiento: circuito");
        a("P0671", "Bujía precalentamiento cilindro 1");
        a("P0672", "Bujía precalentamiento cilindro 2");
        a("P0673", "Bujía precalentamiento cilindro 3");
        a("P0674", "Bujía precalentamiento cilindro 4");
        a("P0700", "Transmisión: falla (ver módulo de caja)");
        a("B0001", "Bolsa de aire del chofer (frontal, etapa 1): circuito abierto. Casi siempre es el cable espiral del volante (clock spring)");
        a("P102B", "Sensor de presión de escape: lee igual a la atmosférica (fuga, manguera del sensor suelta/rota o fuga en el escape)");
        a("P2002", "Filtro de partículas: eficiencia");
        a("P2135", "Sensor del acelerador: correlación A/B");
        a("P2138", "Sensor del pedal: correlación D/E");
        a("P2146", "Inyectores grupo A: circuito");
        a("P2149", "Inyectores grupo B: circuito");
        a("P2228", "Sensor presión atmosférica: señal baja");
        a("P2229", "Sensor presión atmosférica: señal alta");
        a("P2263", "Turbo: rendimiento del sistema de sobrealimentación");
        a("P2413", "EGR: rendimiento del sistema");
        a("P2562", "Sensor posición del VGT: circuito");
        a("P2563", "Sensor posición del VGT: rango");
        a("U0001", "Bus CAN de alta velocidad");
        a("U0073", "Bus de comunicación apagado");
        a("U0100", "Sin comunicación con la ECU del motor");
        a("U0101", "Sin comunicación con la transmisión");
        a("U0121", "Sin comunicación con el ABS");
        a("U0155", "Sin comunicación con el tablero");
    }

    public static String describe(String code) {
        String d = M.get(code);
        if (d != null) return d;
        if (code.length() >= 2 && (code.charAt(1) == '1' || code.charAt(1) == '3'))
            return "Código propio de Nissan (buscar en manual de servicio)";
        return "Sin descripción en la app";
    }
}
