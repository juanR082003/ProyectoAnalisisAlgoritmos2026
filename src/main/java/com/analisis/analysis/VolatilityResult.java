package com.analisis.analysis;

/**
 * Métricas de volatilidad e indicadores de riesgo para un activo.
 * Implementa Comparable para poder ordenar la lista por volatilidad ascendente.
 */
public class VolatilityResult implements Comparable<VolatilityResult> {

    private final String simbolo;
    private final double retornoDiarioMedio;
    private final double desviacionEstandar;
    private final double volAnualizada;
    private final double retornoAcumulado;
    private final String categoriaRiesgo;

    public VolatilityResult(String simbolo,
                             double retornoDiarioMedio,
                             double desviacionEstandar,
                             double volAnualizada,
                             double retornoAcumulado,
                             String categoriaRiesgo) {
        this.simbolo            = simbolo;
        this.retornoDiarioMedio = retornoDiarioMedio;
        this.desviacionEstandar = desviacionEstandar;
        this.volAnualizada      = volAnualizada;
        this.retornoAcumulado   = retornoAcumulado;
        this.categoriaRiesgo    = categoriaRiesgo;
    }

    public String getSimbol()              { return simbolo; }
    public double getRetornoDiarioMedio()  { return retornoDiarioMedio; }
    public double getDesviacionEstandar()  { return desviacionEstandar; }
    public double getVolAnualizada()       { return volAnualizada; }
    public double getRetornoAcumulado()    { return retornoAcumulado; }
    public String getCategoriaRiesgo()     { return categoriaRiesgo; }

    /** Ordena de menor a mayor volatilidad (más conservador primero). */
    @Override
    public int compareTo(VolatilityResult otro) {
        return Double.compare(this.volAnualizada, otro.volAnualizada);
    }

    public String toCsvLine() {
        return String.format(java.util.Locale.US,
            "%s,%.6f,%.6f,%.4f,%.4f,%s",
            simbolo, retornoDiarioMedio, desviacionEstandar,
            volAnualizada, retornoAcumulado, categoriaRiesgo);
    }
}
