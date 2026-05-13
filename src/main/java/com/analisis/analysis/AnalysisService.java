package com.analisis.analysis;

import com.analisis.model.PriceRecord;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;

/**
 * Orquesta el Requerimiento 3:
 *   1. Aplica la ventana deslizante para detectar los dos patrones en todos los activos.
 *   2. Calcula las métricas de volatilidad y clasifica cada activo por riesgo.
 *   3. Genera la lista de activos ordenada por nivel de riesgo (menor → mayor σ_a).
 *   4. Guarda los resultados en data/pattern_results.csv y data/volatility_results.csv.
 */
@Service
public class AnalysisService {

    private final SlidingWindowAnalyzer slidingWindow;
    private final VolatilityAnalyzer    volatilityAnalyzer;

    // Cache accesible por el controlador REST (R4)
    private List<PatternResult>    patronesCache    = new ArrayList<>();
    private List<VolatilityResult> volatilidadCache = new ArrayList<>();

    public AnalysisService(SlidingWindowAnalyzer slidingWindow,
                            VolatilityAnalyzer volatilityAnalyzer) {
        this.slidingWindow      = slidingWindow;
        this.volatilityAnalyzer = volatilityAnalyzer;
    }

    public List<PatternResult>    getPatrones()    { return patronesCache; }
    public List<VolatilityResult> getVolatilidad() { return volatilidadCache; }

    /**
     * Ejecuta el análisis completo de R3 sobre el dataset.
     */
    public void ejecutar(Map<String, List<PriceRecord>> dataset) throws IOException {
        Files.createDirectories(Paths.get("data"));

        List<PatternResult>    patrones    = new ArrayList<>();
        List<VolatilityResult> volatilidad = new ArrayList<>();

        System.out.println("=".repeat(65));
        System.out.println("  R3 — Patrones y Volatilidad");
        System.out.println("=".repeat(65));
        System.out.printf("Ventana deslizante: %d días  |  Umbral volatilidad: %.1f%%%n%n",
            SlidingWindowAnalyzer.WINDOW_SIZE,
            SlidingWindowAnalyzer.UMBRAL_VOLATILIDAD * 100);

        for (Map.Entry<String, List<PriceRecord>> entry : dataset.entrySet()) {
            String              simbolo = entry.getKey();
            List<PriceRecord>   datos   = entry.getValue();

            patrones.add(slidingWindow.analizar(simbolo, datos));
            volatilidad.add(volatilityAnalyzer.calcular(simbolo, datos));
        }

        // Ordenar por volatilidad anualizada (menor = más conservador)
        Collections.sort(volatilidad);

        this.patronesCache    = patrones;
        this.volatilidadCache = volatilidad;

        guardarPatrones(patrones);
        guardarVolatilidad(volatilidad);

        imprimirPatrones(patrones);
        imprimirClasificacion(volatilidad);
    }

    // ── Persistencia ─────────────────────────────────────────────────────────

    private void guardarPatrones(List<PatternResult> resultados) throws IOException {
        String archivo = "data/pattern_results.csv";
        try (BufferedWriter w = new BufferedWriter(new FileWriter(archivo))) {
            w.write("simbolo,nDias,windowSize,frecP1,freqRelP1_%,frecP2,freqRelP2_%");
            w.newLine();
            for (PatternResult r : resultados) {
                w.write(r.toCsvLine());
                w.newLine();
            }
        }
        System.out.println("Patrones guardados: " + archivo);
    }

    private void guardarVolatilidad(List<VolatilityResult> resultados) throws IOException {
        String archivo = "data/volatility_results.csv";
        try (BufferedWriter w = new BufferedWriter(new FileWriter(archivo))) {
            w.write("simbolo,retornoDiarioMedio,desviacionDiaria,volAnualizada,retornoAcumulado,categoria");
            w.newLine();
            for (VolatilityResult r : resultados) {
                w.write(r.toCsvLine());
                w.newLine();
            }
        }
        System.out.println("Volatilidad guardada: " + archivo);
    }

    // ── Salida en consola ─────────────────────────────────────────────────────

    private void imprimirPatrones(List<PatternResult> resultados) {
        // Ordenar por frecuencia del Patrón 1 descendente
        resultados.sort((a, b) ->
            Integer.compare(b.getFrecuenciaRachaAlcista(), a.getFrecuenciaRachaAlcista()));

        System.out.println("\n── Detección de Patrones ──────────────────────────────────────");
        System.out.printf("%-8s  %14s %8s  %14s %8s%n",
            "Símbolo",
            "P1-Alcista", "(%)",
            "P2-Volátil", "(%)");
        System.out.println("-".repeat(65));

        for (PatternResult r : resultados) {
            System.out.printf("%-8s  %14d %7.2f%%  %14d %7.2f%%%n",
                r.getSimbol(),
                r.getFrecuenciaRachaAlcista(),
                r.getFrecuenciaRelativaP1(),
                r.getFrecuenciaClusterVolatil(),
                r.getFrecuenciaRelativaP2());
        }

        System.out.printf("%nP1: racha alcista ≥ %d días consecutivos%n",
            SlidingWindowAnalyzer.WINDOW_SIZE);
        System.out.printf("P2: cluster volátil ≥ %d días con |retorno| > %.1f%%%n",
            SlidingWindowAnalyzer.WINDOW_SIZE,
            SlidingWindowAnalyzer.UMBRAL_VOLATILIDAD * 100);
    }

    private void imprimirClasificacion(List<VolatilityResult> resultados) {
        System.out.println("\n── Clasificación de Riesgo (menor → mayor volatilidad) ────────");
        System.out.printf("%-8s  %12s  %12s  %12s  %12s%n",
            "Símbolo", "σ diaria", "σ anual", "Ret. acum.", "Categoría");
        System.out.println("-".repeat(65));

        String categoriaActual = "";
        for (VolatilityResult r : resultados) {
            if (!r.getCategoriaRiesgo().equals(categoriaActual)) {
                categoriaActual = r.getCategoriaRiesgo();
                System.out.println("  ▶ " + categoriaActual.toUpperCase());
            }
            System.out.printf("  %-8s  %11.4f%%  %11.4f%%  %11.2f%%  %s%n",
                r.getSimbol(),
                r.getDesviacionEstandar() * 100,
                r.getVolAnualizada() * 100,
                r.getRetornoAcumulado() * 100,
                r.getCategoriaRiesgo());
        }

        // Resumen por categoría
        long conservadores = resultados.stream()
            .filter(r -> r.getCategoriaRiesgo().equals("Conservador")).count();
        long moderados = resultados.stream()
            .filter(r -> r.getCategoriaRiesgo().equals("Moderado")).count();
        long agresivos = resultados.stream()
            .filter(r -> r.getCategoriaRiesgo().equals("Agresivo")).count();

        System.out.println("\n" + "=".repeat(65));
        System.out.printf("Conservadores: %d  |  Moderados: %d  |  Agresivos: %d%n",
            conservadores, moderados, agresivos);
    }
}
