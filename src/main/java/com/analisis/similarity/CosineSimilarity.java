package com.analisis.similarity;

import org.springframework.stereotype.Component;

/**
 * Similitud por coseno aplicada a vectores de retornos diarios.
 *
 * ── Fórmula ──────────────────────────────────────────────────────────────────
 *
 *   cos(θ) = (X · Y) / (‖X‖ · ‖Y‖)
 *
 *          = Σ(xi · yi) / ( √Σxi² · √Σyi² )
 *
 *   Donde xi e yi son los retornos diarios de los activos X e Y.
 *
 * ── Interpretación geométrica ────────────────────────────────────────────────
 *   Los retornos diarios de un activo forman un vector en un espacio de
 *   n dimensiones (n = número de días). La similitud por coseno mide el
 *   ÁNGULO entre esos dos vectores:
 *
 *   cos(θ) = +1.0  → θ = 0°   → activos se mueven exactamente igual (mismo "rumbo")
 *   cos(θ) =  0.0  → θ = 90°  → movimientos ortogonales (sin relación)
 *   cos(θ) = -1.0  → θ = 180° → movimientos perfectamente opuestos
 *
 * ── Diferencia con Pearson ────────────────────────────────────────────────────
 *   Pearson resta la media antes de calcular (mide correlación de las
 *   DESVIACIONES respecto a la media). El coseno usa los valores crudos,
 *   por lo que es sensible a si los retornos son positivos o negativos
 *   en promedio:
 *
 *   - Si X siempre sube y Y siempre baja → coseno ≈ -1 aunque Pearson ≈ 1
 *   - Si ambos tienen retorno medio = 0 → coseno ≈ Pearson
 *
 *   Para series de retornos financieros (cuya media suele ser cercana a 0),
 *   ambas métricas producen resultados similares, pero el coseno es más rápido
 *   de calcular (una sola pasada vs dos pasadas de Pearson).
 *
 * ── Complejidad ───────────────────────────────────────────────────────────────
 *   Tiempo:  O(n) — una sola pasada
 *   Espacio: O(1) — solo tres acumuladores (producto punto, normas)
 */
@Component
public class CosineSimilarity {

    /**
     * @param retornosX retornos diarios del activo X (ya alineados por fecha)
     * @param retornosY retornos diarios del activo Y (ya alineados por fecha)
     * @return similitud por coseno en [-1, 1]
     */
    public double calcular(double[] retornosX, double[] retornosY) {
        if (retornosX.length != retornosY.length || retornosX.length == 0) {
            throw new IllegalArgumentException(
                "Los arreglos deben tener la misma longitud y no estar vacíos");
        }

        double productoPunto = 0.0;
        double normaX        = 0.0;
        double normaY        = 0.0;

        // Una sola pasada: calcular producto punto y normas simultáneamente
        for (int i = 0; i < retornosX.length; i++) {
            productoPunto += retornosX[i] * retornosY[i];
            normaX        += retornosX[i] * retornosX[i];
            normaY        += retornosY[i] * retornosY[i];
        }

        double denominador = Math.sqrt(normaX) * Math.sqrt(normaY);

        // Si alguno de los vectores es el vector cero (serie constante),
        // la similitud es indefinida → retornar 0 (sin relación)
        if (denominador == 0.0) return 0.0;

        // Clampear en [-1, 1] para corregir errores de punto flotante
        double resultado = productoPunto / denominador;
        return Math.max(-1.0, Math.min(1.0, resultado));
    }
}
