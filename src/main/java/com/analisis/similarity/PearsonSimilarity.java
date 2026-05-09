package com.analisis.similarity;

import org.springframework.stereotype.Component;

/**
 * Correlación de Pearson aplicada a vectores de retornos diarios.
 *
 * ── Fórmula ──────────────────────────────────────────────────────────────────
 *
 *   r(X,Y) = Σ[(xi - x̄)(yi - ȳ)] / ( √Σ(xi - x̄)² · √Σ(yi - ȳ)² )
 *
 *   Donde:
 *     xi, yi = retorno diario del activo X e Y en el día i
 *     x̄, ȳ  = retorno medio de X e Y respectivamente
 *
 *   Retorno diario: r_t = (Close_t - Close_{t-1}) / Close_{t-1}
 *
 * ── Interpretación ───────────────────────────────────────────────────────────
 *   r ≈ +1.0  → movimiento perfectamente sincronizado (ej: VOO y SPY)
 *   r ≈  0.0  → movimientos independientes (sin relación lineal)
 *   r ≈ -1.0  → movimiento inverso (ej: activos defensivos vs crecimiento)
 *
 *   En finanzas, Pearson sobre retornos mide el BETA relativo entre dos activos:
 *   si r(EC, SPY) = 0.68, el 68% de la variabilidad diaria de EC está
 *   linealmente relacionada con los movimientos del S&P 500.
 *
 *   NOTA: Pearson asume relación lineal. Para relaciones no lineales
 *   o series con desfase temporal, DTW y la similitud por coseno son
 *   complementos necesarios.
 *
 * ── Complejidad ───────────────────────────────────────────────────────────────
 *   Tiempo:  O(n) — dos pasadas (medias y luego covarianza/varianzas)
 *   Espacio: O(1) — solo variables acumuladoras
 */
@Component
public class PearsonSimilarity {

    /**
     * @param retornosX retornos diarios del activo X (ya alineados por fecha)
     * @param retornosY retornos diarios del activo Y (ya alineados por fecha)
     * @return coeficiente de correlación de Pearson en [-1, 1]
     */
    public double calcular(double[] retornosX, double[] retornosY) {
        if (retornosX.length != retornosY.length || retornosX.length == 0) {
            throw new IllegalArgumentException(
                "Los arreglos deben tener la misma longitud y no estar vacíos");
        }

        int n = retornosX.length;

        // Pasada 1: medias
        double mediaX = 0.0, mediaY = 0.0;
        for (int i = 0; i < n; i++) {
            mediaX += retornosX[i];
            mediaY += retornosY[i];
        }
        mediaX /= n;
        mediaY /= n;

        // Pasada 2: covarianza y varianzas
        double covarianza = 0.0;
        double varianzaX  = 0.0;
        double varianzaY  = 0.0;

        for (int i = 0; i < n; i++) {
            double dx = retornosX[i] - mediaX;
            double dy = retornosY[i] - mediaY;
            covarianza += dx * dy;
            varianzaX  += dx * dx;
            varianzaY  += dy * dy;
        }

        double denominador = Math.sqrt(varianzaX * varianzaY);

        // Correlación indefinida si alguna serie es constante (std = 0)
        if (denominador == 0.0) return 0.0;

        // Clampear en [-1, 1] para corregir errores de punto flotante
        double r = covarianza / denominador;
        return Math.max(-1.0, Math.min(1.0, r));
    }
}
