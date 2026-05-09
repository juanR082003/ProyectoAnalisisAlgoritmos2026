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
 * Orquesta el proceso completo de ETL (Extract → Transform → Load).
 *
 *  EXTRACT:   DataFetcher descarga CSV desde Twelve Data vía HTTP
 *             — o carga desde caché local si el archivo ya existe.
 *  TRANSFORM: DataParser  → List<PriceRecord>
 *             DataCleaner → deduplicación, outlier detection, forward-fill
 *  LOAD:      CSV individual por activo + dataset unificado
 *
 * CACHÉ: si data/{SIMBOLO}.csv ya existe, se omite la descarga y se reutiliza
 * el archivo. Para forzar una re-descarga, elimina la carpeta data/ manualmente.
 */
@Service
public class ETLPipeline {

    static final String DIR_DATOS = "data";

    private final DataFetcher fetcher;
    private final DataParser  parser;
    private final DataCleaner cleaner;

    private Map<String, List<PriceRecord>> dataset;

    public ETLPipeline(DataFetcher fetcher, DataParser parser, DataCleaner cleaner) {
        this.fetcher  = fetcher;
        this.parser   = parser;
        this.cleaner  = cleaner;
    }

    public Map<String, List<PriceRecord>> ejecutar() throws Exception {
        Files.createDirectories(Paths.get(DIR_DATOS));

        long finUnix    = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toEpochSecond();
        long inicioUnix = LocalDate.now()
            .minusYears(AssetConfig.ANOS_HISTORICO)
            .atStartOfDay(ZoneOffset.UTC)
            .toEpochSecond();

        LocalDate fechaInicio = LocalDate.now().minusYears(AssetConfig.ANOS_HISTORICO);
        LocalDate fechaFin    = LocalDate.now();

        List<String> simbolos = AssetConfig.SIMBOLOS;

        System.out.println("=".repeat(65));
        System.out.println("  ETL — Análisis de Algoritmos 2026-1");
        System.out.println("=".repeat(65));
        System.out.printf("  Período : %s → %s%n", fechaInicio, fechaFin);
        System.out.printf("  Activos : %d%n%n", simbolos.size());

        Map<String, List<PriceRecord>> todosLosDatos = new LinkedHashMap<>();
        int exitosos = 0, fallidos = 0, desdeCache = 0;

        for (int i = 0; i < simbolos.size(); i++) {
            String simbolo  = simbolos.get(i);
            Path   archivoCsv = Paths.get(DIR_DATOS, simbolo.replace(".", "_") + ".csv");

            System.out.printf("[%2d/%d] %s%n", i + 1, simbolos.size(), simbolo);

            try {
                List<PriceRecord> limpios;

                // ── CACHÉ: si el CSV ya existe, no volver a descargar ─────────
                if (Files.exists(archivoCsv) && Files.size(archivoCsv) > 100) {
                    System.out.printf("  [%s] Cargando desde caché local%n", simbolo);
                    limpios = cargarDesdeCsvLocal(simbolo, archivoCsv);
                    desdeCache++;

                } else {
                    // ── EXTRACT ──────────────────────────────────────────────
                    String csv = fetcher.descargarDatos(simbolo, inicioUnix, finUnix);

                    // ── TRANSFORM: parsing ────────────────────────────────────
                    List<PriceRecord> registros = parser.parsearCsv(simbolo, csv);

                    if (registros.isEmpty()) {
                        System.out.printf("  [%s] Sin datos válidos — omitido%n", simbolo);
                        fallidos++;
                        continue;
                    }

                    // Filtrar al período solicitado (Twelve Data devuelve exactamente
                    // el rango pedido, pero hacemos el filtro como salvaguarda)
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

                    // ── TRANSFORM: limpieza ───────────────────────────────────
                    limpios = cleaner.limpiar(enPeriodo);

                    // ── LOAD: guardar CSV individual (poblará el caché) ────────
                    guardarCsvIndividual(simbolo, limpios, archivoCsv);
                }

                todosLosDatos.put(simbolo, limpios);
                exitosos++;

            } catch (Exception e) {
                System.err.printf("  [%s] ERROR: %s%n", simbolo, e.getMessage());
                fallidos++;
            }
        }

        // ── LOAD: dataset unificado ───────────────────────────────────────────
        System.out.println("\nAlineando datasets...");
        Map<String, List<PriceRecord>> alineados = cleaner.alinearDatasets(todosLosDatos);
        guardarDatasetUnificado(alineados);

        this.dataset = alineados;
        imprimirResumen(alineados, exitosos, fallidos, desdeCache);

        return alineados;
    }

    // ── Caché: leer CSV propio (formato: simbolo,fecha,open,high,low,close,adjClose,volumen,modificado)

    private List<PriceRecord> cargarDesdeCsvLocal(String simbolo, Path path) throws IOException {
        List<PriceRecord> registros = new ArrayList<>();
        List<String> lineas = Files.readAllLines(path);
        for (int i = 1; i < lineas.size(); i++) { // skip header
            String[] c = lineas.get(i).split(",", -1);
            if (c.length < 8) continue;
            try {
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
                // línea malformada — ignorar
            }
        }
        System.out.printf("  [%s] %d registros cargados desde caché%n",
            simbolo, registros.size());
        return registros;
    }

    // ── Métodos de carga (Load) ───────────────────────────────────────────────

    private void guardarCsvIndividual(String simbolo, List<PriceRecord> registros, Path path)
            throws IOException {
        try (BufferedWriter w = new BufferedWriter(new FileWriter(path.toFile()))) {
            w.write("simbolo,fecha,open,high,low,close,adjClose,volumen,modificado");
            w.newLine();
            for (PriceRecord r : registros) {
                w.write(r.toString());
                w.newLine();
            }
        }
    }

    private void guardarDatasetUnificado(Map<String, List<PriceRecord>> datos)
            throws IOException {
        Path archivo = Paths.get(DIR_DATOS, "unified_dataset.csv");
        try (BufferedWriter w = new BufferedWriter(new FileWriter(archivo.toFile()))) {
            w.write("simbolo,fecha,open,high,low,close,adjClose,volumen,modificado");
            w.newLine();
            for (List<PriceRecord> registros : datos.values()) {
                for (PriceRecord r : registros) {
                    w.write(r.toString());
                    w.newLine();
                }
            }
        }
        System.out.println("Dataset unificado: " + archivo);
    }

    // ── Resumen en consola ────────────────────────────────────────────────────

    private void imprimirResumen(Map<String, List<PriceRecord>> datos,
                                  int exitosos, int fallidos, int desdeCache) {
        System.out.println("\n" + "=".repeat(75));
        System.out.println("RESUMEN");
        System.out.println("=".repeat(75));
        System.out.printf("Exitosos: %d  |  Desde caché: %d  |  Fallidos: %d%n%n",
            exitosos, desdeCache, fallidos);

        System.out.printf("%-16s %9s %12s %12s %11s%n",
            "Símbolo", "Registros", "Desde", "Hasta", "Modificados");
        System.out.println("-".repeat(75));

        long totalRegistros = 0;
        for (Map.Entry<String, List<PriceRecord>> entry : datos.entrySet()) {
            List<PriceRecord> r = entry.getValue();
            long modificados = r.stream().filter(PriceRecord::isModificado).count();
            totalRegistros  += r.size();
            System.out.printf("%-16s %9d %12s %12s %11d%n",
                entry.getKey(), r.size(),
                r.isEmpty() ? "—" : r.get(0).getFecha(),
                r.isEmpty() ? "—" : r.get(r.size() - 1).getFecha(),
                modificados);
        }

        System.out.println("=".repeat(75));
        System.out.printf("Total registros en dataset unificado: %,d%n", totalRegistros);
    }

    public Map<String, List<PriceRecord>> getDataset() {
        return dataset;
    }
}
