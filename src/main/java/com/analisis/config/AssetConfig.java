package com.analisis.config;

import java.util.List;

/**
 * Configuración del portafolio de activos financieros a analizar.
 *
 * Define los 22 símbolos en formato Twelve Data (tickers estándar NYSE/NASDAQ,
 * sin sufijo de intercambio). La API de Twelve Data usa simplemente el ticker:
 *   ✓ "VOO"    ← correcto para Twelve Data
 *   ✗ "VOO.US" ← formato incorrecto que devuelve error "invalid symbol"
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
     * Lista de 22 símbolos en formato Twelve Data (ticker puro, sin sufijo .US).
     */
    public static final List<String> SIMBOLOS = List.of(
        // Empresas colombianas - listadas como ADRs en la Bolsa de Nueva York (NYSE)
        "EC",    // Ecopetrol S.A. — empresa petrolera estatal colombiana
        "CIB",   // Bancolombia S.A. — banco más grande de Colombia
        "AVAL",  // Grupo Aval — holding financiero colombiano

        // ETFs con exposición a mercados latinoamericanos
        "ILF",   // iShares Latin America 40 ETF — incluye acciones colombianas
        "EWZ",   // iShares MSCI Brazil ETF — mercado brasileño
        "ARGT",  // Global X MSCI Argentina ETF — mercado argentino

        // ETFs de índices amplios — referencia global para el inversor
        "VOO",   // Vanguard S&P 500 ETF
        "SPY",   // SPDR S&P 500 ETF Trust
        "QQQ",   // Invesco QQQ Trust (Nasdaq 100)
        "IVV",   // iShares Core S&P 500 ETF
        "VTI",   // Vanguard Total Stock Market ETF
        "DIA",   // SPDR Dow Jones Industrial Average ETF
        "IEMG",  // iShares Core MSCI Emerging Markets ETF

        // Renta fija y materias primas — activos defensivos
        "GLD",   // SPDR Gold Shares — precio del oro
        "TLT",   // iShares 20+ Year Treasury Bond ETF — bonos del tesoro EE.UU.
        "EMB",   // iShares JP Morgan USD Emerging Markets Bond ETF

        // ETFs sectoriales — útiles para análisis de correlación sectorial
        "XLF",   // Financial Select Sector SPDR Fund — sector financiero
        "XLE",   // Energy Select Sector SPDR Fund — sector energético
        "XLK",   // Technology Select Sector SPDR Fund — sector tecnológico
        "XLV",   // Health Care Select Sector SPDR Fund — sector salud
        "XLY",   // Consumer Discretionary Select Sector SPDR Fund
        "XLU"    // Utilities Select Sector SPDR Fund — sector servicios públicos
    );

    /* Número de años de historial a descargar para cada activo */
    public static final int ANOS_HISTORICO = 5;
}
