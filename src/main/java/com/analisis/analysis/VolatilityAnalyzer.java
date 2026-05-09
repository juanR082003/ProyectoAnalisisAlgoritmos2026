package com.analisis.analysis;

import com.analisis.model.PriceRecord;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Calcula métricas de dispersión y clasifica cada activo por categoría de riesgo.
 *
 * ── Métricas calculadas ───────────────────────────────────────────────────────
 *
 *   1. Retorno diario: r_t = (close_t - close_{t-1}) / close_{t-1}
 *
 *   2. Retorno medio diario:
 *        r̄ = (1/n) Σ r_t
 *
 *   3. Desviación estándar muestral diaria (corrección de Bessel):
 *        σ_d = √[ Σ(r_t - r̄)² / (n - 1) ]
 *      Se divide por (n-1) y no por n porque estamos ESTIMANDO la varianza
 *      poblacional a partir de una muestra histórica finita.
 *
 *   4. Volatilidad histórica anualizada:
 *        σ_a = σ_d × √252
 *      El factor √252 convierte la volatilidad diaria a anual asumiendo
 *      252 días hábiles de negociación por año. Este es el estándar de la
 *      industria financiera.
 *
 *   5. Retorno acumulado del período:
 *        R = (close_final - close_inicial) / close_inicial
 *
 * ── Clasificación de riesgo ───────────────────────────────────────────────────
 *
 *   Basada en la volatilidad histórica anualizada σ_a:
 *
 *     σ_a < 20%           → Conservador  (bonos, ETFs defensivos)
 *     20% ≤ σ_a < 35%     → Moderado     (ETFs de acciones desarrolladas)
 *     σ_a ≥ 35%           → Agresivo     (mercados emergentes, acciones individuales)
 *
 *   Estos umbrales son estándares en la gestión de portafolios.
 *   En tiempos de crisis (ej: 2020), muchos activos "moderados" superan 35%.
 *
 * ── Complejidad ───────────────────────────────────────────────────────────────
 *   Tiempo:  O(n) — dos pasadas (media y varianza)
 *   Espacio: O(n) — arreglo de retornos
 */
@Component
public class VolatilityAnalyzer {

    private static final double DIAS_HABILES_ANUALES = 252.0;
    private static final double UMBRAL_CONSERVADOR   = 0.20; // σ_a < 20%
    private static final double UMBRAL_MODERADO      = 0.35; // 20% ≤ σ_a < 35%

    /**
     * @param simbolo identificador del activo
     * @param datos   registros de precio ordenados por fecha
     * @return VolatilityResult con todas las métricas y la categoría de riesgo
     */
    public VolatilityResult calcular(String simbolo, List<PriceRecord> datos) {
        double[] retornos = calcularRetornos(datos);

        double media         = calcularMedia(retornos);
        double desviacion    = calcularDesviacionEstandar(retornos, media);
        double volAnualizada = desviacion * Math.sqrt(DIAS_HABILES_ANUALES);
        double retornoAcum   = calcularRetornoAcumulado(datos);
        String categoria     = clasificar(volAnualizada);

        return new VolatilityResult(
            simbolo, media, desviacion, volAnualizada, retornoAcum, categoria);
    }

    // ── Retornos diarios ──────────────────────────────────────────────────────

    private double[] calcularRetornos(List<PriceRecord> datos) {
        double[] retornos = new double[datos.size() - 1];
        for (int i = 1; i < datos.size(); i++) {
            double prev = datos.get(i - 1).getClose();
            double curr = datos.get(i).getClose();
            retornos[i - 1] = (prev == 0) ? 0.0 : (curr - prev) / prev;
        }
        return retornos;
    }

    // ── Media ─────────────────────────────────────────────────────────────────

    private double calcularMedia(double[] retornos) {
        double suma = 0.0;
        for (double r : retornos) suma += r;
        return suma / retornos.length;
    }

    // ── Desviación estándar muestral ──────────────────────────────────────────

    private double calcularDesviacionEstandar(double[] retornos, double media) {
        double sumaCuadrados = 0.0;
        for (double r : retornos) {
            double diff = r - media;
            sumaCuadrados += diff * diff;
        }
        // Bessel's correction: dividir por (n-1) para estimación insesgada
        double varianza = sumaCuadrados / (retornos.length - 1);
        return Math.sqrt(varianza);
    }

    // ── Retorno acumulado ─────────────────────────────────────────────────────

    private double calcularRetornoAcumulado(List<PriceRecord> datos) {
        double inicio = datos.get(0).getClose();
        double fin    = datos.get(datos.size() - 1).getClose();
        return (inicio == 0) ? 0.0 : (fin - inicio) / inicio;
    }

    // ── Clasificación de riesgo ───────────────────────────────────────────────

    private String clasificar(double volAnualizada) {
        if (volAnualizada < UMBRAL_CONSERVADOR) return "Conservador";
        if (volAnualizada < UMBRAL_MODERADO)    return "Moderado";
        return "Agresivo";
    }
}
