package com.analisis.web;

import com.analisis.analysis.PatternResult;
import com.analisis.analysis.VolatilityResult;
import com.analisis.model.PriceRecord;
import com.analisis.similarity.SimilarityResult;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Almacén central en memoria de todos los resultados computados.
 *
 * Actúa como una "base de datos en RAM": los módulos de análisis escriben
 * aquí sus resultados al arrancar, y el controlador REST lee de aquí
 * en cada petición HTTP sin necesidad de recomputar nada.
 *
 * CONCURRENCIA:
 *   Los campos booleanos {@code ready} y {@code etlEnEjecucion} son
 *   {@code volatile} para garantizar visibilidad entre hilos.
 *   El hilo de inicialización escribe, y los hilos HTTP del servidor leen.
 *   Sin volatile, el cambio podría quedar en el caché de CPU y otros hilos
 *   no lo verían inmediatamente.
 *
 * CICLO DE VIDA:
 *   1. Al arrancar: DataInitializer carga todos los datos y llama setReady(true).
 *   2. En operación: DashboardController lee los datos para responder peticiones.
 *   3. Re-ETL: el endpoint /api/etl/ejecutar puede actualizar los datos en caliente.
 */
@Component
public class DataStore {

    /*
     * Indica si los datos están listos para servir.
     * El frontend consulta /api/status y espera a que esto sea true antes de renderizar.
     */
    private volatile boolean ready = false;

    /*
     * Indica si el proceso ETL está corriendo en este momento.
     * Evita lanzar dos ETL simultáneos si el usuario hace doble clic en el botón.
     */
    private volatile boolean etlEnEjecucion = false;

    /*
     * Mensaje del último error de ETL (null si el último ETL fue exitoso).
     * Se muestra en la interfaz si el proceso falla.
     */
    private volatile String etlMensajeError = null;

    /* Dataset principal: mapa símbolo → lista ordenada de PriceRecord */
    private Map<String, List<PriceRecord>> dataset;

    /* Lista ordenada de símbolos del portafolio (22 activos) */
    private List<String> symbols = new ArrayList<>();

    /* Resultados de similitud: 231 pares comparados con 4 métricas */
    private List<SimilarityResult> similarityResults = new ArrayList<>();

    /* Resultados de volatilidad: ordenados de menor a mayor σ_anual */
    private List<VolatilityResult> volatilityResults = new ArrayList<>();

    /* Resultados de patrones: frecuencias de P1 y P2 por activo */
    private List<PatternResult> patternResults = new ArrayList<>();

    // ── Getters y Setters ─────────────────────────────────────────────────────

    public boolean isReady()                         { return ready; }
    public void    setReady(boolean ready)           { this.ready = ready; }

    public boolean isEtlEnEjecucion()                       { return etlEnEjecucion; }
    public void    setEtlEnEjecucion(boolean etlEnEjecucion){ this.etlEnEjecucion = etlEnEjecucion; }

    public String  getEtlMensajeError()                     { return etlMensajeError; }
    public void    setEtlMensajeError(String msg)           { this.etlMensajeError = msg; }

    public Map<String, List<PriceRecord>> getDataset()             { return dataset; }
    public void setDataset(Map<String, List<PriceRecord>> dataset) { this.dataset = dataset; }

    public List<String> getSymbols()                      { return symbols; }
    public void         setSymbols(List<String> symbols)  { this.symbols = symbols; }

    public List<SimilarityResult> getSimilarityResults()                       { return similarityResults; }
    public void setSimilarityResults(List<SimilarityResult> list)              { this.similarityResults = list; }

    public List<VolatilityResult> getVolatilityResults()                       { return volatilityResults; }
    public void setVolatilityResults(List<VolatilityResult> list)              { this.volatilityResults = list; }

    public List<PatternResult> getPatternResults()                    { return patternResults; }
    public void setPatternResults(List<PatternResult> list)           { this.patternResults = list; }
}
