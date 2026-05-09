package com.analisis;

import com.analisis.analysis.AnalysisService;
import com.analisis.etl.ETLPipeline;
import com.analisis.model.PriceRecord;
import com.analisis.similarity.SimilarityResult;
import com.analisis.similarity.SimilarityService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.List;
import java.util.Map;

@SpringBootApplication
public class ProyectoApplication implements CommandLineRunner {

    private final ETLPipeline       etlPipeline;
    private final SimilarityService similarityService;
    private final AnalysisService   analysisService;

    public ProyectoApplication(ETLPipeline etlPipeline,
                                SimilarityService similarityService,
                                AnalysisService analysisService) {
        this.etlPipeline       = etlPipeline;
        this.similarityService = similarityService;
        this.analysisService   = analysisService;
    }

    public static void main(String[] args) {
        SpringApplication.run(ProyectoApplication.class, args);
    }

    @Override
    public void run(String... args) throws Exception {
        // ── R1: ETL (carga desde caché si los CSV ya existen) ─────────────────
        Map<String, List<PriceRecord>> dataset = etlPipeline.ejecutar();

        if (dataset.size() < 2) {
            System.err.println("Dataset insuficiente para el análisis.");
            return;
        }

        // ── R2: Similitud ─────────────────────────────────────────────────────
        System.out.println("\n" + "=".repeat(65));
        System.out.println("  R2 — Algoritmos de Similitud");
        System.out.println("=".repeat(65));

        List<SimilarityResult> similitudes = similarityService.compararTodos(dataset);
        similarityService.guardarResultados(similitudes, dataset);
        similarityService.imprimirResumen(similitudes);

        System.out.println("\nComparación individual de ejemplo:");
        mostrarComparacion("EC",  "VOO", dataset);
        mostrarComparacion("VOO", "SPY", dataset);
        mostrarComparacion("GLD", "SPY", dataset);

        // ── R3: Patrones y Volatilidad ─────────────────────────────────────────
        analysisService.ejecutar(dataset);
    }

    private void mostrarComparacion(String a, String b,
                                     Map<String, List<PriceRecord>> dataset) {
        try {
            SimilarityResult r = similarityService.comparar(a, b, dataset);
            System.out.println("  " + r);
        } catch (Exception e) {
            System.err.printf("  No se pudo comparar %s vs %s: %s%n", a, b, e.getMessage());
        }
    }
}
