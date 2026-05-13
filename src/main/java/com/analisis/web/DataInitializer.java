package com.analisis.web;

import com.analisis.analysis.AnalysisService;
import com.analisis.etl.ETLPipeline;
import com.analisis.model.PriceRecord;
import com.analisis.similarity.SimilarityResult;
import com.analisis.similarity.SimilarityService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Carga todos los datos al arrancar la aplicación.
 * Orden: ETL (caché) → Similitud → Análisis → DataStore.setReady(true)
 * Mientras no esté listo, el controlador responde HTTP 503.
 */
@Component
public class DataInitializer implements ApplicationRunner {

    private final ETLPipeline       etlPipeline;
    private final SimilarityService similarityService;
    private final AnalysisService   analysisService;
    private final DataStore         dataStore;

    public DataInitializer(ETLPipeline etlPipeline,
                            SimilarityService similarityService,
                            AnalysisService analysisService,
                            DataStore dataStore) {
        this.etlPipeline       = etlPipeline;
        this.similarityService = similarityService;
        this.analysisService   = analysisService;
        this.dataStore         = dataStore;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        System.out.println("[Dashboard] Iniciando carga de datos...");

        // R1: ETL desde caché (rápido si los CSV ya existen)
        Map<String, List<PriceRecord>> dataset = etlPipeline.ejecutar();
        dataStore.setDataset(dataset);
        dataStore.setSymbols(new ArrayList<>(dataset.keySet()));

        if (dataset.size() < 2) {
            System.err.println("[Dashboard] Dataset insuficiente — verifica el ETL.");
            return;
        }

        // R2: Similitud
        List<SimilarityResult> similitudes = similarityService.compararTodos(dataset);
        similarityService.guardarResultados(similitudes, dataset);
        dataStore.setSimilarityResults(similitudes);

        // R3: Patrones y volatilidad
        analysisService.ejecutar(dataset);
        dataStore.setPatternResults(analysisService.getPatrones());
        dataStore.setVolatilityResults(analysisService.getVolatilidad());

        dataStore.setReady(true);
        System.out.println("[Dashboard] Datos listos. Abre http://localhost:8080");
    }
}
