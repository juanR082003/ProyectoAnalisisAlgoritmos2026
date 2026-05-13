package com.analisis.etl;

import com.analisis.config.AssetConfig;
import com.analisis.model.PriceRecord;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Orquestador del proceso ETL (Extract → Transform → Load).
 *
 * FLUJO COMPLETO:
 *   Para cada activo del portafolio:
 *     EXTRACT:   DataFetcher descarga el CSV desde Twelve Data vía HTTP
 *     TRANSFORM: DataParser  convierte el CSV en List<PriceRecord>
 *                DataCleaner aplica deduplicación, detección de outliers y forward-fill
 *     LOAD:      Se guarda un CSV individual en data/{SIMBOLO}.csv
 *
 *   Al finalizar todos los activos:
 *     LOAD: Se alinean los datasets al rango de fechas común y se guarda
 *           data/unified_dataset.csv con todos los activos consolidados.
 *
 * SISTEMA DE CACHÉ LOCAL:
 *   Si data/{SIMBOLO}.csv ya existe (de una ejecución anterior), se carga
 *   desde disco sin hacer peticiones a la API. Esto permite reusar los datos
 *   sin consumir cuota de la API y arrancar la app en segundos.
 *
 *   Para forzar una nueva descarga (ignorando el caché), se puede llamar
 *   ejecutar(true). Esto elimina los CSV existentes y re-descarga todo.
 *
 * REPRODUCIBILIDAD:
 *   Cualquier evaluador puede ejecutar el proyecto y obtener los mismos
 *   resultados configurando su propia API key de Twelve Data.
 */
@Service
public class ETLPipeline {

    /* Directorio donde se guardan los CSV individuales y el dataset unificado */
    static final String DIR_DATOS = "data";

    private final DataFetcher fetcher;
    private final DataParser  parser;
    private final DataCleaner cleaner;

    /*
     * Dataset en memoria: accesible por otros módulos (R2, R3, R4)
     * sin necesidad de releer los archivos CSV del disco.
     */
    private Map<String, List<PriceRecord>> dataset;

    public ETLPipeline(DataFetcher fetcher, DataParser parser, DataCleaner cleaner) {
        this.fetcher  = fetcher;
        this.parser   = parser;
        this.cleaner  = cleaner;
    }

    /**
     * Ejecuta el ETL usando caché si está disponible (comportamiento normal).
     * Equivale a llamar ejecutar(false).
     */
    public Map<String, List<PriceRecord>> ejecutar() throws Exception {
        return ejecutar(false);
    }

    /**
     * Ejecuta el proceso ETL completo.
     *
     * @param forzarDescarga si es true, elimina los CSV existentes y
     *                       re-descarga todos los activos desde la API.
     *                       Si es false, usa el caché local cuando existe.
     * @return mapa símbolo → lista de registros, alineado por rango de fechas común
     */
    public Map<String, List<PriceRecord>> ejecutar(boolean forzarDescarga) throws Exception {
        // Crear el directorio data/ si no existe
        Files.createDirectories(Paths.get(DIR_DATOS));

        // Calcular el período de descarga: desde hace 5 años hasta hoy
        long finUnix    = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toEpochSecond();
        long inicioUnix = LocalDate.now()
            .minusYears(AssetConfig.ANOS_HISTORICO)
            .atStartOfDay(ZoneOffset.UTC)
            .toEpochSecond();

        LocalDate fechaInicio = LocalDate.now().minusYears(AssetConfig.ANOS_HISTORICO);
        LocalDate fechaFin    = LocalDate.now();

        List<String> simbolos = AssetConfig.SIMBOLOS;

        // ── Encabezado informativo ────────────────────────────────────────────
        System.out.println("=".repeat(65));
        System.out.println("  ETL — Análisis de Algoritmos 2026-1");
        System.out.println("=".repeat(65));
        System.out.printf("  Período  : %s → %s%n", fechaInicio, fechaFin);
        System.out.printf("  Activos  : %d%n", simbolos.size());
        System.out.printf("  Modo     : %s%n%n",
            forzarDescarga ? "FORZAR NUEVA DESCARGA (ignorar caché)" : "Usar caché si existe");

        Map<String, List<PriceRecord>> todosLosDatos = new LinkedHashMap<>();
        int exitosos = 0, fallidos = 0, desdeCache = 0;

        // ── Procesar cada activo del portafolio ───────────────────────────────
        for (int i = 0; i < simbolos.size(); i++) {
            String simbolo    = simbolos.get(i);
            Path   archivoCsv = Paths.get(DIR_DATOS, simbolo.replace(".", "_") + ".csv");

            System.out.printf("[%2d/%d] %s%n", i + 1, simbolos.size(), simbolo);

            try {
                List<PriceRecord> limpios;

                /*
                 * DECISIÓN DE CACHÉ:
                 * Si el archivo ya existe Y no se está forzando la descarga →
                 *   cargar desde disco (sin petición a la API)
                 * Si no existe O se está forzando →
                 *   ejecutar el flujo completo Extract→Transform
                 */
                boolean usarCache = !forzarDescarga
                    && Files.exists(archivoCsv)
                    && Files.size(archivoCsv) > 100;

                if (usarCache) {
                    // ── DESDE CACHÉ: leer el CSV local ────────────────────────
                    System.out.printf("  [%s] Cargando desde caché local%n", simbolo);
                    limpios = cargarDesdeCsvLocal(simbolo, archivoCsv);
                    desdeCache++;

                } else {
                    // ── EXTRACT: descargar CSV desde Twelve Data ──────────────
                    String csv = fetcher.descargarDatos(simbolo, inicioUnix, finUnix);

                    // ── TRANSFORM (1/2): parsear CSV → List<PriceRecord> ──────
                    List<PriceRecord> registros = parser.parsearCsv(simbolo, csv);

                    if (registros.isEmpty()) {
                        System.out.printf("  [%s] Sin datos válidos — omitido%n", simbolo);
                        fallidos++;
                        continue;
                    }

                    /*
                     * Filtrar al período de 5 años solicitado.
                     * Twelve Data devuelve exactamente el rango pedido, pero
                     * este filtro adicional actúa como salvaguarda.
                     */
                    List<PriceRecord> enPeriodo = new ArrayList<>();
                    for (PriceRecord r : registros) {
                        if (!r.getFecha().isBefore(fechaInicio)
                                && !r.getFecha().isAfter(fechaFin)) {
                            enPeriodo.add(r);
                        }
                    }

                    if (enPeriodo.isEmpty()) {
                        System.out.printf("  [%s] Sin datos en el período — omitido%n", simbolo);
                        fallidos++;
                        continue;
                    }

                    // ── TRANSFORM (2/2): limpiar datos ────────────────────────
                    limpios = cleaner.limpiar(enPeriodo);

                    // ── LOAD: guardar CSV individual en disco ─────────────────
                    guardarCsvIndividual(simbolo, limpios, archivoCsv);
                }

                // Acumular en el mapa general para la alineación posterior
                todosLosDatos.put(simbolo, limpios);
                exitosos++;

            } catch (Exception e) {
                System.err.printf("  [%s] ERROR: %s%n", simbolo, e.getMessage());
                fallidos++;
            }
        }

        // ── Alineación y dataset unificado ────────────────────────────────────
        System.out.println("\nAlineando datasets al rango de fechas común...");
        /*
         * La alineación calcula la INTERSECCIÓN de los rangos de fechas de todos
         * los activos, garantizando que el dataset unificado tenga las mismas fechas
         * para todos. Esto es necesario para los algoritmos de similitud (R2) y
         * el heatmap de correlaciones (R4).
         */
        Map<String, List<PriceRecord>> alineados = cleaner.alinearDatasets(todosLosDatos);

        // ── LOAD: guardar dataset unificado ───────────────────────────────────
        guardarDatasetUnificado(alineados);

        // Actualizar el dataset en memoria para que el controlador REST pueda servirlo
        this.dataset = alineados;

        imprimirResumen(alineados, exitosos, fallidos, desdeCache);

        return alineados;
    }

    // ── LOAD: leer CSV del caché local ────────────────────────────────────────

    /**
     * Lee un CSV guardado previamente por este mismo ETL.
     * Formato propio: simbolo,fecha,open,high,low,close,adjClose,volumen,modificado
     *
     * @param simbolo identificador del activo
     * @param path    ruta del archivo CSV
     * @return lista de PriceRecord leídos del archivo
     */
    private List<PriceRecord> cargarDesdeCsvLocal(String simbolo, Path path) throws IOException {
        List<PriceRecord> registros = new ArrayList<>();
        List<String> lineas = Files.readAllLines(path);

        // Saltar la línea 0 (encabezado)
        for (int i = 1; i < lineas.size(); i++) {
            String[] c = lineas.get(i).split(",", -1);
            if (c.length < 8) continue;
            try {
                // Posición de cada campo según el encabezado del CSV propio
                LocalDate fecha    = LocalDate.parse(c[1].trim());
                double    open     = Double.parseDouble(c[2].trim());
                double    high     = Double.parseDouble(c[3].trim());
                double    low      = Double.parseDouble(c[4].trim());
                double    close    = Double.parseDouble(c[5].trim());
                double    adjClose = Double.parseDouble(c[6].trim());
                long      volumen  = Long.parseLong(c[7].trim());
                boolean   modif    = c.length > 8 && Boolean.parseBoolean(c[8].trim());

                PriceRecord r = new PriceRecord(
                    simbolo, fecha, open, high, low, close, adjClose, volumen);
                r.setModificado(modif);
                registros.add(r);
            } catch (Exception e) {
                // Línea malformada (puede ocurrir si el archivo fue editado manualmente)
            }
        }
        System.out.printf("  [%s] %d registros cargados desde caché%n",
            simbolo, registros.size());
        return registros;
    }

    // ── LOAD: guardar CSV individual ──────────────────────────────────────────

    private void guardarCsvIndividual(String simbolo, List<PriceRecord> registros, Path path)
            throws IOException {
        try (BufferedWriter w = new BufferedWriter(new FileWriter(path.toFile()))) {
            // Encabezado del CSV
            w.write("simbolo,fecha,open,high,low,close,adjClose,volumen,modificado");
            w.newLine();
            // Una línea por registro (PriceRecord.toString() usa Locale.US para el punto decimal)
            for (PriceRecord r : registros) {
                w.write(r.toString());
                w.newLine();
            }
        }
    }

    // ── LOAD: dataset unificado ───────────────────────────────────────────────

    private void guardarDatasetUnificado(Map<String, List<PriceRecord>> datos)
            throws IOException {
        Path archivo = Paths.get(DIR_DATOS, "unified_dataset.csv");
        try (BufferedWriter w = new BufferedWriter(new FileWriter(archivo.toFile()))) {
            w.write("simbolo,fecha,open,high,low,close,adjClose,volumen,modificado");
            w.newLine();
            // Escribir todos los activos en orden
            for (List<PriceRecord> registros : datos.values()) {
                for (PriceRecord r : registros) {
                    w.write(r.toString());
                    w.newLine();
                }
            }
        }
        System.out.println("Dataset unificado guardado: " + archivo);
    }

    // ── Resumen en consola ────────────────────────────────────────────────────

    private void imprimirResumen(Map<String, List<PriceRecord>> datos,
                                  int exitosos, int fallidos, int desdeCache) {
        System.out.println("\n" + "=".repeat(75));
        System.out.println("RESUMEN ETL");
        System.out.println("=".repeat(75));
        System.out.printf("Exitosos: %d  |  Desde caché: %d  |  Fallidos: %d%n%n",
            exitosos, desdeCache, fallidos);

        System.out.printf("%-16s %9s %12s %12s %11s%n",
            "Símbolo", "Registros", "Desde", "Hasta", "Modificados");
        System.out.println("-".repeat(75));

        long totalRegistros = 0;
        for (Map.Entry<String, List<PriceRecord>> entry : datos.entrySet()) {
            List<PriceRecord> r = entry.getValue();
            long modificados    = r.stream().filter(PriceRecord::isModificado).count();
            totalRegistros     += r.size();
            System.out.printf("%-16s %9d %12s %12s %11d%n",
                entry.getKey(), r.size(),
                r.isEmpty() ? "—" : r.get(0).getFecha(),
                r.isEmpty() ? "—" : r.get(r.size() - 1).getFecha(),
                modificados);
        }

        System.out.println("=".repeat(75));
        System.out.printf("Total registros en dataset unificado: %,d%n", totalRegistros);
    }

    /** Devuelve el dataset en memoria (para acceso desde otros módulos). */
    public Map<String, List<PriceRecord>> getDataset() {
        return dataset;
    }
}
