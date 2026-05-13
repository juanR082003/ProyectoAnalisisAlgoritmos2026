package com.analisis.config;

import java.util.List;

/**
 * Configuración del portafolio de activos financieros a analizar.
 *
 * Define los símbolos de los 22 activos en formato Twelve Data (.US = NYSE/NASDAQ).
 * Esta lista es usada por ETLPipeline para descargar datos históricos.
 *
 * Clasificación del portafolio:
 *   - Empresas colombianas como ADRs en NYSE: EC, CIB, AVAL
 *   - ETFs con exposición a Latinoamérica: ILF, EWZ, ARGT
 *   - Índices amplios del mercado estadounidense: VOO, SPY, QQQ, IVV, VTI, DIA, IEMG
 *   - Renta fija y materias primas: GLD, TLT, EMB
 *   - ETFs sectoriales: XLF, XLE, XLK, XLV, XLY, XLU
 */
public class AssetConfig {

    /**
     * Lista de símbolos en formato Twelve Data.
     * El sufijo .US indica que cotizan en NYSE o NASDAQ.
     */
    public static final List<String> SIMBOLOS = List.of(
        // Empresas colombianas - listadas como ADRs en la Bolsa de Nueva York (NYSE)
        "EC.US",    // Ecopetrol S.A. — empresa petrolera estatal colombiana
        "CIB.US",   // Bancolombia S.A. — banco más grande de Colombia
        "AVAL.US",  // Grupo Aval — holding financiero colombiano

        // ETFs con exposición a mercados latinoamericanos
        "ILF.US",   // iShares Latin America 40 ETF — incluye acciones colombianas
        "EWZ.US",   // iShares MSCI Brazil ETF — mercado brasileño
        "ARGT.US",  // Global X MSCI Argentina ETF — mercado argentino

        // ETFs de índices amplios — referencia global para el inversor
        "VOO.US",   // Vanguard S&P 500 ETF
        "SPY.US",   // SPDR S&P 500 ETF Trust
        "QQQ.US",   // Invesco QQQ Trust (Nasdaq 100)
        "IVV.US",   // iShares Core S&P 500 ETF
        "VTI.US",   // Vanguard Total Stock Market ETF
        "DIA.US",   // SPDR Dow Jones Industrial Average ETF
        "IEMG.US",  // iShares Core MSCI Emerging Markets ETF

        // Renta fija y materias primas — activos defensivos
        "GLD.US",   // SPDR Gold Shares — precio del oro
        "TLT.US",   // iShares 20+ Year Treasury Bond ETF — bonos del tesoro EE.UU.
        "EMB.US",   // iShares JP Morgan USD Emerging Markets Bond ETF

        // ETFs sectoriales — útiles para análisis de correlación sectorial
        "XLF.US",   // Financial Select Sector SPDR Fund — sector financiero
        "XLE.US",   // Energy Select Sector SPDR Fund — sector energético
        "XLK.US",   // Technology Select Sector SPDR Fund — sector tecnológico
        "XLV.US",   // Health Care Select Sector SPDR Fund — sector salud
        "XLY.US",   // Consumer Discretionary Select Sector SPDR Fund
        "XLU.US"    // Utilities Select Sector SPDR Fund — sector servicios públicos
    );

    /* Número de años de historial a descargar para cada activo */
    public static final int ANOS_HISTORICO = 5;
}
