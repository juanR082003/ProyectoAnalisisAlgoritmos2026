package com.analisis.similarity;

/**
 * Resultado de comparar dos activos con los cuatro algoritmos de similitud.
 * Objeto inmutable — se construye una vez y no se modifica.
 */
public class SimilarityResult {

    private final String simboloA;
    private final String simboloB;
    private final int    nObservaciones;  // días alineados usados en el cálculo

    // ── Resultados por algoritmo ──────────────────────────────────────────────

    /** Distancia Euclidiana sobre precios normalizados (Z-score). Rango: [0, ∞) */
    private final double distanciaEuclidiana;

    /** Similitud Euclidiana derivada: 1/(1+d). Rango: (0, 1]. Mayor = más similar */
    private final double similitudEuclidiana;

    /** Correlación de Pearson sobre retornos diarios. Rango: [-1, 1] */
    private final double pearson;

    /** Distancia DTW sobre retornos diarios (con banda Sakoe-Chiba). Rango: [0, ∞) */
    private final double distanciaDTW;

    /** Similitud por coseno sobre retornos diarios. Rango: [-1, 1] */
    private final double coseno;

    public SimilarityResult(String simboloA, String simboloB, int nObservaciones,
                             double distanciaEuclidiana, double pearson,
                             double distanciaDTW, double coseno) {
        this.simboloA            = simboloA;
        this.simboloB            = simboloB;
        this.nObservaciones      = nObservaciones;
        this.distanciaEuclidiana = distanciaEuclidiana;
        this.similitudEuclidiana = 1.0 / (1.0 + distanciaEuclidiana);
        this.pearson             = pearson;
        this.distanciaDTW        = distanciaDTW;
        this.coseno              = coseno;
    }

    // ── Getters ───────────────────────────────────────────────────────────────

    public String getSimboloA()             { return simboloA; }
    public String getSimboloB()             { return simboloB; }
    public int    getNObservaciones()       { return nObservaciones; }
    public double getDistanciaEuclidiana()  { return distanciaEuclidiana; }
    public double getSimilitudEuclidiana()  { return similitudEuclidiana; }
    public double getPearson()              { return pearson; }
    public double getDistanciaDTW()         { return distanciaDTW; }
    public double getCoseno()               { return coseno; }

    /** Línea CSV para exportar los resultados */
    public String toCsvLine() {
        return String.format(java.util.Locale.US,
            "%s,%s,%d,%.6f,%.6f,%.6f,%.6f",
            simboloA, simboloB, nObservaciones,
            similitudEuclidiana, pearson, distanciaDTW, coseno);
    }

    @Override
    public String toString() {
        return String.format(
            "%-8s vs %-8s | Euclid: %6.4f | Pearson: %+6.4f | DTW: %9.4f | Coseno: %+6.4f",
            simboloA, simboloB,
            similitudEuclidiana, pearson, distanciaDTW, coseno);
    }
}
