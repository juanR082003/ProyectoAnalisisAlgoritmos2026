package com.analisis.web;

import com.analisis.analysis.AnalysisService;
import com.analisis.analysis.PatternResult;
import com.analisis.analysis.VolatilityResult;
import com.analisis.etl.ETLPipeline;
import com.analisis.model.PriceRecord;
import com.analisis.similarity.SimilarityResult;
import com.analisis.similarity.SimilarityService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * Controlador REST del dashboard (Requerimientos 4 y 5).
 *
 * Expone los datos calculados por el backend como endpoints HTTP que
 * devuelven JSON. El frontend JavaScript consume estos endpoints para
 * renderizar el heatmap, el candlestick y los gráficos de riesgo.
 *
 * ENDPOINTS DISPONIBLES:
 *   GET  /api/status            → estado del servidor (listo o cargando)
 *   GET  /api/assets            → lista de 22 símbolos del portafolio
 *   GET  /api/dataset/{symbol}  → OHLCV + SMA-20 + SMA-50 para gráfico de velas
 *   GET  /api/pearson-matrix    → matriz de correlación 22×22
 *   GET  /api/similarity        → 231 pares con 4 métricas de similitud
 *   GET  /api/volatility        → clasificación de riesgo ordenada por σ_a
 *   GET  /api/patterns          → frecuencia de patrones P1 y P2
 *   POST /api/etl/ejecutar      → lanza nuevo proceso ETL (en segundo plano)
 *
 * NOTA SOBRE LA SMA (Media Móvil Simple):
 *   Se calcula aquí con el algoritmo de suma deslizante O(n), implementado
 *   manualmente sin librerías externas (cumple el requisito del proyecto).
 */
@RestController
@RequestMapping("/api")
public class DashboardController {

    private final DataStore         dataStore;
    private final ETLPipeline       etlPipeline;
    private final SimilarityService similarityService;
    private final AnalysisService   analysisService;

    public DashboardController(DataStore dataStore,
                                ETLPipeline etlPipeline,
                                SimilarityService similarityService,
                                AnalysisService analysisService) {
        this.dataStore         = dataStore;
        this.etlPipeline       = etlPipeline;
        this.similarityService = similarityService;
        this.analysisService   = analysisService;
    }

    // ── Endpoint: estado del servidor ─────────────────────────────────────────

    /**
     * El frontend consulta este endpoint cada 2.5 segundos al cargar.
     * Cuando ready=true, el dashboard se hace visible.
     */
    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("ready",           dataStore.isReady());
        resp.put("etlEnEjecucion",  dataStore.isEtlEnEjecucion());
        resp.put("activos",         dataStore.getSymbols().size());
        // Incluir mensaje de error del ETL si hubo uno
        if (dataStore.getEtlMensajeError() != null) {
            resp.put("etlError", dataStore.getEtlMensajeError());
        }
        return resp;
    }

    // ── Endpoint: lista de activos ────────────────────────────────────────────

    @GetMapping("/assets")
    public ResponseEntity<?> assets() {
        if (!dataStore.isReady()) return loading();
        return ResponseEntity.ok(dataStore.getSymbols());
    }

    // ── Endpoint: datos OHLCV + SMA para el gráfico de velas ─────────────────

    /**
     * Devuelve el historial de precios de un activo junto con las medias móviles.
     *
     * @param symbol símbolo del activo (ej: "EC.US", "VOO.US")
     * @param days   número de registros recientes a incluir (default: 252 = ~1 año)
     */
    @GetMapping("/dataset/{symbol}")
    public ResponseEntity<?> dataset(@PathVariable String symbol,
                                      @RequestParam(defaultValue = "252") int days) {
        if (!dataStore.isReady()) return loading();

        // Buscar el activo en el dataset
        List<PriceRecord> records = dataStore.getDataset().get(symbol);
        if (records == null) {
            return ResponseEntity.notFound().build();
        }

        // Tomar solo los últimos 'days' registros para no enviar demasiado JSON al cliente
        int fromIndex = Math.max(0, records.size() - days);
        List<PriceRecord> slice = records.subList(fromIndex, records.size());

        /*
         * Para calcular la SMA del slice, necesitamos precios previos al slice
         * (los primeros 19 o 49 días de la SMA-20/50 requieren datos anteriores).
         * Por eso se pasa el arreglo COMPLETO de cierres, y se extrae solo el slice.
         */
        double[] todosLosCierres = extraerCierres(records);

        // Calcular SMA-20 y SMA-50 con el algoritmo de suma deslizante O(n)
        Double[] sma20 = calcularSMA(todosLosCierres, 20, fromIndex, records.size());
        Double[] sma50 = calcularSMA(todosLosCierres, 50, fromIndex, records.size());

        // Construir la respuesta: lista de objetos con fecha y precios OHLCV
        List<Map<String, Object>> data = new ArrayList<>();
        for (int i = 0; i < slice.size(); i++) {
            PriceRecord r = slice.get(i);
            Map<String, Object> punto = new LinkedHashMap<>();
            punto.put("date",   r.getFecha().toString()); // formato ISO: "2025-05-05"
            punto.put("open",   round(r.getOpen()));
            punto.put("high",   round(r.getHigh()));
            punto.put("low",    round(r.getLow()));
            punto.put("close",  round(r.getClose()));
            punto.put("volume", r.getVolumen());
            data.add(punto);
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("symbol",  symbol);
        resp.put("records", data);
        resp.put("sma20",   Arrays.asList(sma20)); // null donde no hay datos suficientes
        resp.put("sma50",   Arrays.asList(sma50));
        return ResponseEntity.ok(resp);
    }

    // ── Endpoint: matriz de correlación de Pearson ────────────────────────────

    /**
     * Construye la matriz 22×22 a partir de los 231 resultados de similitud.
     * La diagonal siempre es 1.0 (correlación del activo consigo mismo).
     * La matriz es simétrica: correlación(A,B) = correlación(B,A).
     */
    @GetMapping("/pearson-matrix")
    public ResponseEntity<?> pearsonMatrix() {
        if (!dataStore.isReady()) return loading();

        List<String> symbols = dataStore.getSymbols();

        // Crear índice símbolo → posición en la matriz para acceso O(1)
        Map<String, Integer> idx = new LinkedHashMap<>();
        for (int i = 0; i < symbols.size(); i++) idx.put(symbols.get(i), i);

        int n = symbols.size();
        double[][] matrix = new double[n][n];

        // La diagonal (activo vs sí mismo) siempre tiene correlación perfecta = 1.0
        for (int i = 0; i < n; i++) matrix[i][i] = 1.0;

        // Llenar las celdas off-diagonal con los valores calculados en R2
        for (SimilarityResult r : dataStore.getSimilarityResults()) {
            Integer i = idx.get(r.getSimboloA());
            Integer j = idx.get(r.getSimboloB());
            if (i != null && j != null) {
                // La matriz es simétrica: llenar ambas celdas espejo
                matrix[i][j] = round(r.getPearson());
                matrix[j][i] = round(r.getPearson());
            }
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("symbols", symbols);
        resp.put("matrix",  matrix);
        return ResponseEntity.ok(resp);
    }

    // ── Endpoint: resultados de similitud ─────────────────────────────────────

    /** Devuelve los 231 pares con sus 4 métricas de similitud. */
    @GetMapping("/similarity")
    public ResponseEntity<?> similarity() {
        if (!dataStore.isReady()) return loading();

        List<Map<String, Object>> lista = new ArrayList<>();
        for (SimilarityResult r : dataStore.getSimilarityResults()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("simboloA",            r.getSimboloA());
            m.put("simboloB",            r.getSimboloB());
            m.put("nObservaciones",      r.getNObservaciones());
            m.put("similitudEuclidiana", round(r.getSimilitudEuclidiana()));
            m.put("pearson",             round(r.getPearson()));
            m.put("dtwDistancia",        round(r.getDistanciaDTW()));
            m.put("coseno",              round(r.getCoseno()));
            lista.add(m);
        }
        return ResponseEntity.ok(lista);
    }

    // ── Endpoint: clasificación de riesgo ─────────────────────────────────────

    /** Devuelve los 22 activos ordenados de menor a mayor volatilidad anualizada. */
    @GetMapping("/volatility")
    public ResponseEntity<?> volatility() {
        if (!dataStore.isReady()) return loading();

        List<Map<String, Object>> lista = new ArrayList<>();
        for (VolatilityResult r : dataStore.getVolatilityResults()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("simbolo",          r.getSimbol());
            // Convertir a porcentaje para facilitar la visualización en el frontend
            m.put("desviacionDiaria", round(r.getDesviacionEstandar() * 100));
            m.put("volAnualizada",    round(r.getVolAnualizada() * 100));
            m.put("retornoAcumulado", round(r.getRetornoAcumulado() * 100));
            m.put("categoria",        r.getCategoriaRiesgo());
            lista.add(m);
        }
        return ResponseEntity.ok(lista);
    }

    // ── Endpoint: frecuencia de patrones ─────────────────────────────────────

    /** Devuelve las frecuencias de P1 (racha alcista) y P2 (cluster volátil) por activo. */
    @GetMapping("/patterns")
    public ResponseEntity<?> patterns() {
        if (!dataStore.isReady()) return loading();

        List<Map<String, Object>> lista = new ArrayList<>();
        for (PatternResult r : dataStore.getPatternResults()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("simbolo",      r.getSimbol());
            m.put("nDias",        r.getNDias());
            m.put("frecuenciaP1", r.getFrecuenciaRachaAlcista());
            m.put("freqRelP1",    round(r.getFrecuenciaRelativaP1()));
            m.put("frecuenciaP2", r.getFrecuenciaClusterVolatil());
            m.put("freqRelP2",    round(r.getFrecuenciaRelativaP2()));
            lista.add(m);
        }
        return ResponseEntity.ok(lista);
    }

    // ── Endpoint: ejecutar ETL ────────────────────────────────────────────────

    /**
     * Lanza el proceso ETL en un hilo de fondo sin bloquear el servidor HTTP.
     *
     * El cliente recibe respuesta inmediata ("ETL iniciado") y puede consultar
     * /api/status para saber cuándo terminó (ready=true y etlEnEjecucion=false).
     *
     * @param forzar si es true, ignora el caché y re-descarga todos los activos
     *               desde Twelve Data. Si es false, usa los CSV existentes.
     */
    @PostMapping("/etl/ejecutar")
    public ResponseEntity<?> ejecutarEtl(
            @RequestParam(defaultValue = "false") boolean forzar) {

        // Evitar dos ETL simultáneos
        if (dataStore.isEtlEnEjecucion()) {
            return ResponseEntity.status(409)
                .body(Map.of("mensaje", "El proceso ETL ya está en ejecución. Espera a que termine."));
        }

        // Marcar como en ejecución y no listo (el frontend mostrará pantalla de carga)
        dataStore.setEtlEnEjecucion(true);
        dataStore.setReady(false);
        dataStore.setEtlMensajeError(null);

        System.out.printf("[ETL] Iniciado desde el dashboard (forzar=%b)%n", forzar);

        /*
         * Ejecutar el ETL en un hilo separado (new Thread).
         * Si lo ejecutáramos directamente aquí, bloquearíamos el hilo HTTP
         * y el cliente no recibiría respuesta hasta que terminara (~3 minutos).
         */
        final boolean forzarFinal = forzar;
        new Thread(() -> {
            try {
                // ── EXTRACT + TRANSFORM + LOAD (R1) ──────────────────────────
                Map<String, List<PriceRecord>> dataset = etlPipeline.ejecutar(forzarFinal);
                dataStore.setDataset(dataset);
                dataStore.setSymbols(new ArrayList<>(dataset.keySet()));

                // ── SIMILITUD (R2) ────────────────────────────────────────────
                List<SimilarityResult> similitudes =
                    similarityService.compararTodos(dataset);
                similarityService.guardarResultados(similitudes, dataset);
                dataStore.setSimilarityResults(similitudes);

                // ── PATRONES Y VOLATILIDAD (R3) ───────────────────────────────
                analysisService.ejecutar(dataset);
                dataStore.setPatternResults(analysisService.getPatrones());
                dataStore.setVolatilityResults(analysisService.getVolatilidad());

                // Marcar todo como listo → el frontend puede renderizar el dashboard
                dataStore.setReady(true);
                System.out.println("[ETL] Proceso completado. Dashboard actualizado.");

            } catch (Exception e) {
                // Si falla, guardar el mensaje de error para mostrarlo en el dashboard
                dataStore.setEtlMensajeError(e.getMessage());
                System.err.println("[ETL] Error: " + e.getMessage());
            } finally {
                // Siempre desmarcar "en ejecución" al terminar (con o sin error)
                dataStore.setEtlEnEjecucion(false);
            }
        }, "hilo-etl").start(); // nombre del hilo para facilitar depuración

        return ResponseEntity.ok(Map.of(
            "mensaje", "ETL iniciado. Consulta /api/status para ver el progreso.",
            "forzar",  forzar
        ));
    }

    // ── Utilidades ────────────────────────────────────────────────────────────

    /** Respuesta estándar cuando los datos aún no están listos. */
    private ResponseEntity<Map<String, String>> loading() {
        return ResponseEntity.status(503)
            .body(Map.of("message", "Datos cargando... reintenta en unos segundos."));
    }

    /** Redondea a 4 decimales para reducir el tamaño de las respuestas JSON. */
    private double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    /** Extrae el arreglo de precios de cierre de una lista de registros. */
    private double[] extraerCierres(List<PriceRecord> records) {
        double[] cierres = new double[records.size()];
        for (int i = 0; i < records.size(); i++) {
            cierres[i] = records.get(i).getClose();
        }
        return cierres;
    }

    /**
     * Calcula la Media Móvil Simple (SMA) con el algoritmo de suma deslizante.
     *
     * Fórmula: SMA_t = (1/ventana) × Σ Close_{t-ventana+1 .. t}
     *
     * Optimización O(n): en lugar de sumar 'ventana' valores en cada posición,
     * se mantiene una suma acumulada. Al avanzar un día:
     *   - Se SUMA el nuevo precio que entra a la ventana
     *   - Se RESTA el precio que sale de la ventana (el más antiguo)
     * Así cada posición cuesta O(1) en lugar de O(ventana).
     *
     * @param cierres  arreglo completo de precios de cierre del activo
     * @param ventana  tamaño de la ventana (20 o 50 días)
     * @param desde    índice de inicio del slice que se enviará al cliente
     * @param hasta    índice de fin del slice (exclusivo)
     * @return arreglo de SMA del slice; null donde no hay suficientes datos previos
     */
    private Double[] calcularSMA(double[] cierres, int ventana, int desde, int hasta) {
        int sliceSize = hasta - desde;
        Double[] sma  = new Double[sliceSize]; // null = insuficientes datos para esta posición

        double suma = 0;
        for (int i = 0; i < hasta; i++) {
            suma += cierres[i]; // agregar el precio que entra a la ventana

            // Cuando la ventana está "llena", restar el precio que sale por la izquierda
            if (i >= ventana) {
                suma -= cierres[i - ventana];
            }

            // Solo guardar en el resultado si estamos dentro del slice solicitado
            if (i >= desde) {
                // Solo calcular SMA cuando hay suficientes datos (ventana completa)
                sma[i - desde] = (i >= ventana - 1) ? round(suma / ventana) : null;
            }
        }
        return sma;
    }
}
