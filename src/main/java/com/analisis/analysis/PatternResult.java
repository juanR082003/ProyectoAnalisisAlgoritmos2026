package com.analisis.analysis;

/**
 * Resultado del análisis de patrones (ventana deslizante) para un activo.
 */
public class PatternResult {

    private final String simbolo;
    private final int    nDias;           // días hábiles analizados
    private final int    windowSize;      // tamaño de la ventana usada

    // Patrón 1: racha alcista ≥ windowSize días consecutivos al alza
    private final int frecuenciaRachaAlcista;

    // Patrón 2: cluster de alta volatilidad ≥ windowSize días con |retorno| > umbral
    private final int frecuenciaClusterVolatil;
    private final double umbralVolatilidad; // umbral usado para Patrón 2

    public PatternResult(String simbolo, int nDias, int windowSize,
                          int frecuenciaRachaAlcista,
                          int frecuenciaClusterVolatil,
                          double umbralVolatilidad) {
        this.simbolo                = simbolo;
        this.nDias                  = nDias;
        this.windowSize             = windowSize;
        this.frecuenciaRachaAlcista = frecuenciaRachaAlcista;
        this.frecuenciaClusterVolatil = frecuenciaClusterVolatil;
        this.umbralVolatilidad      = umbralVolatilidad;
    }

    public String getSimbol()                   { return simbolo; }
    public int    getNDias()                    { return nDias; }
    public int    getWindowSize()               { return windowSize; }
    public int    getFrecuenciaRachaAlcista()   { return frecuenciaRachaAlcista; }
    public int    getFrecuenciaClusterVolatil() { return frecuenciaClusterVolatil; }
    public double getUmbralVolatilidad()        { return umbralVolatilidad; }

    /** Frecuencia relativa del Patrón 1 (ocurrencias por cada 100 ventanas) */
    public double getFrecuenciaRelativaP1() {
        int ventanasTotales = nDias - windowSize + 1;
        if (ventanasTotales <= 0) return 0;
        return (double) frecuenciaRachaAlcista / ventanasTotales * 100;
    }

    /** Frecuencia relativa del Patrón 2 */
    public double getFrecuenciaRelativaP2() {
        int ventanasTotales = (nDias - 1) - windowSize + 1; // sobre retornos (n-1 elementos)
        if (ventanasTotales <= 0) return 0;
        return (double) frecuenciaClusterVolatil / ventanasTotales * 100;
    }

    public String toCsvLine() {
        return String.format(java.util.Locale.US,
            "%s,%d,%d,%d,%.2f,%d,%.2f",
            simbolo, nDias, windowSize,
            frecuenciaRachaAlcista, getFrecuenciaRelativaP1(),
            frecuenciaClusterVolatil, getFrecuenciaRelativaP2());
    }
}
