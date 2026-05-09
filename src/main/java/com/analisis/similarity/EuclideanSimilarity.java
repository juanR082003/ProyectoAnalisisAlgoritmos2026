package com.analisis.similarity;

import org.springframework.stereotype.Component;

/**
 * Distancia Euclidiana sobre series de precios normalizadas (Z-score).
 *
 * ── Fórmula ──────────────────────────────────────────────────────────────────
 *
 *   Dado que dos activos pueden tener escalas de precio muy distintas
 *   (ej: EC ≈ $10 vs SPY ≈ $590), se aplica normalización Z-score antes
 *   de calcular la distancia:
 *
 *     z_i = (x_i - μ_x) / σ_x
 *
 *   Distancia Euclidiana normalizada:
 *
 *     d(X, Y) = √( Σ (z_xi - z_yi)² )   para i = 1..n
 *
 *   Similitud derivada (convierte distancia a rango (0, 1]):
 *
 *     similitud(X, Y) = 1 / (1 + d(X, Y))
 *
 * ── Interpretación ───────────────────────────────────────────────────────────
 *   - d = 0   → series idénticas en forma  → similitud = 1.0
 *   - d → ∞   → series completamente distintas → similitud → 0.0
 *   La Euclidiana mide diferencias punto a punto; es sensible al desfase
 *   temporal (si una serie va "adelantada" respecto a otra, la distancia
 *   será grande aunque sus formas sean similares).
 *
 * ── Complejidad ───────────────────────────────────────────────────────────────
 *   Normalización Z-score: O(n) — dos pasadas (media y desviación)
 *   Distancia:             O(n) — una pasada
 *   TOTAL:                 O(n)   tiempo · O(n) espacio (copia normalizada)
 */
@Component
public class EuclideanSimilarity {

    /**
     * @param precios arreglo de precios de cierre ya alineados por fecha
     * @return distancia Euclidiana sobre versiones Z-score normalizadas
     */
    public double calcularDistancia(double[] precios) {
        throw new UnsupportedOperationException("Usa calcularDistancia(double[], double[])");
    }

    public double calcularDistancia(double[] x, double[] y) {
        if (x.length != y.length || x.length == 0) {
            throw new IllegalArgumentException(
                "Los arreglos deben tener la misma longitud y no estar vacíos");
        }

        double[] xNorm = normalizarZScore(x);
        double[] yNorm = normalizarZScore(y);

        double suma = 0.0;
        for (int i = 0; i < xNorm.length; i++) {
            double diff = xNorm[i] - yNorm[i];
            suma += diff * diff;
        }
        return Math.sqrt(suma);
    }

    /** Convierte distancia a similitud en rango (0, 1]. */
    public double calcularSimilitud(double[] x, double[] y) {
        return 1.0 / (1.0 + calcularDistancia(x, y));
    }

    // ── Normalización Z-score ─────────────────────────────────────────────────
    // z_i = (x_i - media) / desvEstd
    // Resultado: media ≈ 0, desviación estándar ≈ 1
    private double[] normalizarZScore(double[] arr) {
        // Pasada 1: calcular media
        double media = 0.0;
        for (double v : arr) media += v;
        media /= arr.length;

        // Pasada 2: calcular desviación estándar poblacional
        double varianza = 0.0;
        for (double v : arr) {
            double d = v - media;
            varianza += d * d;
        }
        double std = Math.sqrt(varianza / arr.length);

        // Serie constante → no se puede normalizar → devolver ceros
        if (std == 0.0) return new double[arr.length];

        double[] normalizado = new double[arr.length];
        for (int i = 0; i < arr.length; i++) {
            normalizado[i] = (arr[i] - media) / std;
        }
        return normalizado;
    }
}
