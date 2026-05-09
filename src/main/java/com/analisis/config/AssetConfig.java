package com.analisis.config;

import java.util.List;

public class AssetConfig {

    /*
     * 22 activos en formato Alpha Vantage (tickers estándar NYSE/NASDAQ).
     *
     * Empresas colombianas listadas como ADRs en NYSE:
     *   EC   → Ecopetrol S.A.
     *   CIB  → Bancolombia S.A.
     *   AVAL → Grupo Aval Acciones y Valores
     *
     * ETFs con exposición a Latinoamérica:
     *   ILF  → iShares Latin America 40 (incluye acciones colombianas)
     *   EWZ  → iShares MSCI Brazil
     *   ARGT → Global X MSCI Argentina
     *
     * Índices amplios y renta fija:
     *   VOO, SPY, QQQ, IVV, VTI, DIA, IEMG, GLD, TLT, EMB
     *
     * ETFs sectoriales (útiles para análisis de correlación):
     *   XLF, XLE, XLK, XLV, XLY, XLU
     */
    public static final List<String> SIMBOLOS = List.of(
        "EC", "CIB", "AVAL",
        "ILF", "EWZ", "ARGT",
        "VOO", "SPY", "QQQ", "IVV", "VTI", "DIA", "IEMG",
        "GLD", "TLT", "EMB",
        "XLF", "XLE", "XLK", "XLV", "XLY", "XLU"
    );

    public static final int ANOS_HISTORICO = 5;
}
