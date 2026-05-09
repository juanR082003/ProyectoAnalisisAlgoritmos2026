package com.analisis.model;

import java.time.LocalDate;

public class PriceRecord {

    private String simbolo;
    private LocalDate fecha;
    private double open;
    private double high;
    private double low;
    private double close;
    private double adjClose;
    private long volumen;
    /*
     * modificado = true indica que este registro fue alterado durante la limpieza:
     *   - forward-fill (gap entre registros consecutivos)
     *   - outlier detectado (retorno diario anómalo, se marca pero no se elimina)
     */
    private boolean modificado;

    public PriceRecord() {}

    public PriceRecord(String simbolo, LocalDate fecha, double open, double high,
                       double low, double close, double adjClose, long volumen) {
        this.simbolo  = simbolo;
        this.fecha    = fecha;
        this.open     = open;
        this.high     = high;
        this.low      = low;
        this.close    = close;
        this.adjClose = adjClose;
        this.volumen  = volumen;
        this.modificado = false;
    }

    /** Retorno diario respecto al registro anterior: (close - closePrev) / closePrev */
    public double getRetornoDiario(PriceRecord anterior) {
        if (anterior == null || anterior.getClose() == 0) return 0.0;
        return (this.close - anterior.getClose()) / anterior.getClose();
    }

    // ── Getters y setters ────────────────────────────────────────────────────

    public String getSimbolo()             { return simbolo; }
    public void   setSimbolo(String s)     { this.simbolo = s; }

    public LocalDate getFecha()            { return fecha; }
    public void      setFecha(LocalDate f) { this.fecha = f; }

    public double getOpen()                { return open; }
    public void   setOpen(double v)        { this.open = v; }

    public double getHigh()                { return high; }
    public void   setHigh(double v)        { this.high = v; }

    public double getLow()                 { return low; }
    public void   setLow(double v)         { this.low = v; }

    public double getClose()               { return close; }
    public void   setClose(double v)       { this.close = v; }

    public double getAdjClose()            { return adjClose; }
    public void   setAdjClose(double v)    { this.adjClose = v; }

    public long   getVolumen()             { return volumen; }
    public void   setVolumen(long v)       { this.volumen = v; }

    public boolean isModificado()          { return modificado; }
    public void    setModificado(boolean b){ this.modificado = b; }

    /** Formato CSV: una línea por registro (Locale.US garantiza punto decimal) */
    @Override
    public String toString() {
        return String.format(java.util.Locale.US,
            "%s,%s,%.4f,%.4f,%.4f,%.4f,%.4f,%d,%b",
            simbolo, fecha, open, high, low, close, adjClose, volumen, modificado);
    }
}
