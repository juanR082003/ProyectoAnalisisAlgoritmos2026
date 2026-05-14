package com.analisis.analysis;

import com.analisis.model.PriceRecord;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Detecta patrones en series de precios usando ventana deslizante (sliding window).
 *
 * ── Algoritmo general ────────────────────────────────────────────────────────
 *
 *   Para i = 0 hasta (n - windowSize):
 *       ventana = datos[i .. i + windowSize - 1]
 *       si patrón(ventana): frecuencia++
 *
 *   Complejidad: O(n × windowSize) ≈ O(n) ya que windowSize es constante.
 *   Con salida anticipada (break en el primer día que no cumple), el caso
 *   promedio es significativamente mejor que el peor caso.
 *
 * ── Patrón 1: Racha alcista ───────────────────────────────────────────────────
 *
 *   Definición formal: una ventana W de WINDOW_SIZE días consecutivos tal que
 *     close[t] > close[t-1]   para todo t en W
 *
 *   Semántica: mini-tendencia alcista sostenida.
 *   Se aplica sobre precios de cierre.
 *
 * ── Patrón 2: Cluster de alta volatilidad ────────────────────────────────────
 *
 *   Definición formal: una ventana W de WINDOW_SIZE días consecutivos tal que
 *     |r_t| > UMBRAL_VOLATILIDAD   para todo t en W
 *
 *   Donde r_t = (close_t - close_{t-1}) / close_{t-1} es el retorno diario.
 *   Semántica: período de estrés o euforia de mercado sostenido.
 *   Complementa el Patrón 1: P1 detecta dirección, P2 detecta magnitud.
 */
@Component
public class SlidingWindowAnalyzer {

    public static final int    WINDOW_SIZE        = 3;      // días de la ventana
    public static final double UMBRAL_VOLATILIDAD = 0.015;  // 1.5% de retorno diario

    /**
     * Analiza los dos patrones usando la ventana por defecto (WINDOW_SIZE = 3).
     */
    public PatternResult analizar(String simbolo, List<PriceRecord> datos) {
        return analizar(simbolo, datos, WINDOW_SIZE);
    }

    /**
     * Analiza los dos patrones para un activo con una ventana de tamaño configurable.
     *
     * @param simbolo   identificador del activo
     * @param datos     lista de registros de precio ordenados por fecha
     * @param ventana   número de días consecutivos que debe durar el patrón
     * @return PatternResult con las frecuencias de ambos patrones
     */
    public PatternResult analizar(String simbolo, List<PriceRecord> datos, int ventana) {
        if (datos.size() < ventana + 1) {
            return new PatternResult(simbolo, datos.size(), ventana,
                0, 0, UMBRAL_VOLATILIDAD);
        }

        double[] cierres  = extraerCierres(datos);
        double[] retornos = calcularRetornos(cierres);

        int p1 = contarPatron1(cierres,  ventana);
        int p2 = contarPatron2(retornos, ventana);

        return new PatternResult(simbolo, datos.size(), ventana,
            p1, p2, UMBRAL_VOLATILIDAD);
    }

    // ── Patrón 1 ──────────────────────────────────────────────────────────────

    /**
     * Cuenta ventanas de `ventana` días donde TODOS los días son alcistas
     * (close[t] > close[t-1]).
     *
     * Complejidad: O(n × ventana) peor caso · O(n) promedio con salida anticipada.
     */
    private int contarPatron1(double[] cierres, int ventana) {
        int frecuencia = 0;
        int n = cierres.length;

        for (int i = 0; i <= n - ventana - 1; i++) {
            boolean patronCumplido = true;

            for (int j = i + 1; j <= i + ventana; j++) {
                if (cierres[j] <= cierres[j - 1]) {
                    patronCumplido = false;
                    break; // salida anticipada
                }
            }

            if (patronCumplido) frecuencia++;
        }

        return frecuencia;
    }

    // ── Patrón 2 ──────────────────────────────────────────────────────────────

    /**
     * Cuenta ventanas de `ventana` días donde TODOS los retornos superan
     * en valor absoluto el UMBRAL_VOLATILIDAD.
     *
     * Complejidad: O(n × ventana) peor caso · O(n) promedio con salida anticipada.
     */
    private int contarPatron2(double[] retornos, int ventana) {
        int frecuencia = 0;
        int n = retornos.length;

        for (int i = 0; i <= n - ventana; i++) {
            boolean patronCumplido = true;

            for (int j = i; j < i + ventana; j++) {
                if (Math.abs(retornos[j]) <= UMBRAL_VOLATILIDAD) {
                    patronCumplido = false;
                    break;
                }
            }

            if (patronCumplido) frecuencia++;
        }

        return frecuencia;
    }

    // ── Utilidades ────────────────────────────────────────────────────────────

    private double[] extraerCierres(List<PriceRecord> datos) {
        double[] cierres = new double[datos.size()];
        for (int i = 0; i < datos.size(); i++) {
            cierres[i] = datos.get(i).getClose();
        }
        return cierres;
    }

    private double[] calcularRetornos(double[] precios) {
        double[] retornos = new double[precios.length - 1];
        for (int i = 1; i < precios.length; i++) {
            retornos[i - 1] = precios[i - 1] == 0
                ? 0.0
                : (precios[i] - precios[i - 1]) / precios[i - 1];
        }
        return retornos;
    }
}
