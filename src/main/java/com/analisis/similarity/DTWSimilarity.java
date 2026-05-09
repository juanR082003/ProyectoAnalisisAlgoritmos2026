package com.analisis.similarity;

import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Dynamic Time Warping (DTW) con banda de Sakoe-Chiba.
 *
 * ── Motivación ───────────────────────────────────────────────────────────────
 *   La distancia Euclidiana compara puntos en posiciones idénticas (i con i).
 *   Si dos activos tienen el mismo patrón de subida pero uno va "adelantado"
 *   dos días respecto al otro, la Euclidiana los verá como muy distintos.
 *
 *   DTW resuelve esto buscando el ALINEAMIENTO ÓPTIMO (no necesariamente
 *   1-a-1) entre dos secuencias, permitiendo que un punto de X se corresponda
 *   con varios puntos de Y y viceversa.
 *
 * ── Algoritmo (Programación Dinámica) ────────────────────────────────────────
 *
 *   1. Construir matriz de costos locales C[n x m]:
 *      C[i][j] = |x_i - y_j|
 *
 *   2. Construir matriz de costos acumulados DTW[n x m]:
 *      DTW[0][0] = C[0][0]
 *      DTW[i][0] = C[i][0] + DTW[i-1][0]
 *      DTW[0][j] = C[0][j] + DTW[0][j-1]
 *      DTW[i][j] = C[i][j] + min( DTW[i-1][j],    ← inserción
 *                                  DTW[i][j-1],    ← eliminación
 *                                  DTW[i-1][j-1] ) ← coincidencia
 *
 *   3. La distancia DTW = DTW[n-1][m-1]
 *
 * ── Optimización: Banda de Sakoe-Chiba ───────────────────────────────────────
 *   El DTW estándar es O(n²). La banda de Sakoe-Chiba restringe el cálculo
 *   a una franja diagonal de ancho w: solo se calculan celdas donde |i-j| ≤ w.
 *
 *   Complejidad con banda:  O(n × w)  tiempo · O(n × w) espacio
 *   Complejidad sin banda:  O(n²)     tiempo · O(n²)    espacio
 *
 *   Con w = 10% de n (126 días para 1260 días hábiles):
 *     Sin banda: 1.26M operaciones por par
 *     Con banda: 159K operaciones por par  → ~8x más rápido
 *
 *   Para 231 pares (22 activos × 21 / 2):
 *     Sin banda: ~291M operaciones  → ~0.3 s
 *     Con banda: ~37M operaciones   → ~0.04 s
 *
 * ── Interpretación ───────────────────────────────────────────────────────────
 *   Distancia DTW = 0     → series idénticas
 *   Distancia DTW grande  → series muy distintas en forma
 *   A diferencia de Pearson, DTW captura similitudes no lineales y con desfase.
 */
@Component
public class DTWSimilarity {

    /** Ancho de la banda Sakoe-Chiba como fracción de la longitud de la serie */
    private static final double FRACCION_BANDA = 0.10;

    /**
     * Calcula la distancia DTW usando la banda de Sakoe-Chiba.
     *
     * @param x retornos diarios del activo X (ya alineados)
     * @param y retornos diarios del activo Y (ya alineados)
     * @return distancia DTW normalizada (dividida por n para ser comparable
     *         entre series de distinto tamaño)
     */
    public double calcular(double[] x, double[] y) {
        if (x.length != y.length || x.length == 0) {
            throw new IllegalArgumentException(
                "Los arreglos deben tener la misma longitud y no estar vacíos");
        }
        int w = Math.max(1, (int)(x.length * FRACCION_BANDA));
        return calcularConBanda(x, y, w);
    }

    /**
     * Versión sin banda (O(n²)) — más lenta pero exacta.
     * Se incluye para demostrar la diferencia de complejidad.
     */
    public double calcularSinBanda(double[] x, double[] y) {
        return calcularConBanda(x, y, x.length);
    }

    // ── Implementación con banda Sakoe-Chiba ──────────────────────────────────

    public double calcularConBanda(double[] x, double[] y, int w) {
        int n = x.length;
        int m = y.length;

        // Matriz de costos acumulados; celdas fuera de la banda = +∞
        double[][] dtw = new double[n][m];
        for (double[] fila : dtw) Arrays.fill(fila, Double.MAX_VALUE / 2);

        for (int i = 0; i < n; i++) {
            // Solo calcular dentro de la banda: |i - j| ≤ w
            int jIni = Math.max(0, i - w);
            int jFin = Math.min(m - 1, i + w);

            for (int j = jIni; j <= jFin; j++) {
                double costoLocal = Math.abs(x[i] - y[j]);

                if (i == 0 && j == 0) {
                    dtw[i][j] = costoLocal;
                } else if (i == 0) {
                    // Solo se puede venir de la izquierda
                    dtw[i][j] = costoLocal + dtw[i][j - 1];
                } else if (j == 0) {
                    // Solo se puede venir de arriba
                    dtw[i][j] = costoLocal + dtw[i - 1][j];
                } else {
                    // Mínimo de los tres predecesores permitidos
                    double minPrev = Math.min(
                        Math.min(dtw[i - 1][j],     // inserción
                                 dtw[i][j - 1]),    // eliminación
                                 dtw[i - 1][j - 1]  // coincidencia (diagonal)
                    );
                    dtw[i][j] = costoLocal + minPrev;
                }
            }
        }

        // Normalizar por n para que sea comparable entre series de distinto tamaño
        return dtw[n - 1][m - 1] / n;
    }
}
