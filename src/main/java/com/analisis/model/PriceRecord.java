package com.analisis.model;

import java.time.LocalDate;

/**
 * Modelo de datos para un registro de precio histórico de un activo financiero.
 *
 * Cada instancia representa UN día de negociación de UN activo.
 * Los campos OHLCV (Open, High, Low, Close, Volume) son los estándar
 * de la industria financiera para representar el comportamiento diario de un activo.
 *
 * El campo {@code modificado} es un indicador de calidad del dato:
 *   - false → dato original de la fuente (Twelve Data)
 *   - true  → dato alterado durante el proceso de limpieza (outlier detectado
 *              o día rellenado por forward-fill ante un gap en la serie)
 */
public class PriceRecord {

    /* Ticker del activo (ej: "EC.US", "VOO.US") */
    private String simbolo;

    /* Fecha del día de negociación */
    private LocalDate fecha;

    /* Precio de apertura — primer precio del día */
    private double open;

    /* Precio máximo alcanzado durante el día */
    private double high;

    /* Precio mínimo alcanzado durante el día */
    private double low;

    /* Precio de cierre — último precio del día */
    private double close;

    /* Precio de cierre ajustado — corrige splits y dividendos */
    private double adjClose;

    /* Volumen de negociación — número de acciones/unidades transadas */
    private long volumen;

    /*
     * Indicador de modificación durante la limpieza:
     *   - Outlier: retorno diario que superó el umbral del 50%
     *   - Forward-fill: día sintético insertado para rellenar un gap temporal
     */
    private boolean modificado;

    /* Constructor vacío — requerido para carga desde CSV */
    public PriceRecord() {}

    /**
     * Constructor principal. Se usa durante el proceso de parsing del CSV
     * descargado desde Twelve Data.
     */
    public PriceRecord(String simbolo, LocalDate fecha, double open, double high,
                       double low, double close, double adjClose, long volumen) {
        this.simbolo   = simbolo;
        this.fecha     = fecha;
        this.open      = open;
        this.high      = high;
        this.low       = low;
        this.close     = close;
        this.adjClose  = adjClose;
        this.volumen   = volumen;
        this.modificado = false; // por defecto el dato es original
    }

    /**
     * Calcula el retorno diario respecto al registro del día anterior.
     *
     * Fórmula: r_t = (Close_t - Close_{t-1}) / Close_{t-1}
     *
     * Este cálculo es fundamental para los algoritmos de similitud (R2)
     * y volatilidad (R3), ya que los retornos son comparables entre activos
     * de diferente escala de precio.
     *
     * @param anterior registro del día anterior (puede ser null)
     * @return retorno diario como proporción (0.05 = 5%), o 0.0 si no hay anterior
     */
    public double getRetornoDiario(PriceRecord anterior) {
        // Si no hay registro anterior o el precio es cero, el retorno es indeterminado
        if (anterior == null || anterior.getClose() == 0) return 0.0;
        return (this.close - anterior.getClose()) / anterior.getClose();
    }

    // ── Getters y Setters ─────────────────────────────────────────────────────

    public String    getSimbolo()              { return simbolo; }
    public void      setSimbolo(String s)      { this.simbolo = s; }

    public LocalDate getFecha()                { return fecha; }
    public void      setFecha(LocalDate f)     { this.fecha = f; }

    public double    getOpen()                 { return open; }
    public void      setOpen(double v)         { this.open = v; }

    public double    getHigh()                 { return high; }
    public void      setHigh(double v)         { this.high = v; }

    public double    getLow()                  { return low; }
    public void      setLow(double v)          { this.low = v; }

    public double    getClose()                { return close; }
    public void      setClose(double v)        { this.close = v; }

    public double    getAdjClose()             { return adjClose; }
    public void      setAdjClose(double v)     { this.adjClose = v; }

    public long      getVolumen()              { return volumen; }
    public void      setVolumen(long v)        { this.volumen = v; }

    public boolean   isModificado()            { return modificado; }
    public void      setModificado(boolean b)  { this.modificado = b; }

    /**
     * Serializa el registro en formato CSV.
     * Se usa Locale.US para garantizar punto decimal (.) en lugar de coma (,),
     * evitando corrupción de datos en sistemas con configuración regional en español.
     */
    @Override
    public String toString() {
        return String.format(java.util.Locale.US,
            "%s,%s,%.4f,%.4f,%.4f,%.4f,%.4f,%d,%b",
            simbolo, fecha, open, high, low, close, adjClose, volumen, modificado);
    }
}
