package com.analisis.similarity;

import com.analisis.model.PriceRecord;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.*;

/**
 * Orquesta el Requerimiento 2: compara activos con los 4 algoritmos de similitud.
 *
 * Flujo por cada par (A, B):
 *   1. Alinear por fecha: encontrar fechas comunes → extraer precios de cierre
 *   2. Calcular retornos diarios a partir de los precios alineados
 *   3. Ejecutar los 4 algoritmos con los datos preparados
 *   4. Empaquetar resultados en SimilarityResult
 *
 * Datos de entrada:
 *   - Euclidiana: arreglo de PRECIOS DE CIERRE (normalización Z-score interna)
 *   - Pearson, DTW, Coseno: arreglo de RETORNOS DIARIOS
 *
 * Para el portafolio de 22 activos, calcula C(22,2) = 231 pares.
 * Guarda los resultados en data/similarity_results.csv y data/pearson_matrix.csv.
 */
@Service
public class SimilarityService {

    private final EuclideanSimilarity euclidean;
    private final PearsonSimilarity   pearson;
    private final DTWSimilarity       dtw;
    private final CosineSimilarity    cosine;

    public SimilarityService(EuclideanSimilarity euclidean,
                              PearsonSimilarity pearson,
                              DTWSimilarity dtw,
                              CosineSimilarity cosine) {
        this.euclidean = euclidean;
        this.pearson   = pearson;
        this.dtw       = dtw;
        this.cosine    = cosine;
    }

    // ── API pública ───────────────────────────────────────────────────────────

    /** Compara dos activos específicos. */
    public SimilarityResult comparar(String simboloA, String simboloB,
                                      Map<String, List<PriceRecord>> dataset) {
        List<PriceRecord> dataA = dataset.get(simboloA);
        List<PriceRecord> dataB = dataset.get(simboloB);

        if (dataA == null || dataB == null) {
            throw new IllegalArgumentException(
                "Símbolo no encontrado en el dataset: " +
                (dataA == null ? simboloA : simboloB));
        }

        return calcularPar(simboloA, simboloB, dataA, dataB);
    }

    /** Compara todos los pares posibles del portafolio C(n,2). */
    public List<SimilarityResult> compararTodos(Map<String, List<PriceRecord>> dataset) {
        List<String> simbolos = new ArrayList<>(dataset.keySet());
        List<SimilarityResult> resultados = new ArrayList<>();

        int total = simbolos.size() * (simbolos.size() - 1) / 2;
        System.out.printf("Calculando similitud para %d pares...%n", total);

        int contador = 0;
        for (int i = 0; i < simbolos.size(); i++) {
            for (int j = i + 1; j < simbolos.size(); j++) {
                String sA = simbolos.get(i);
                String sB = simbolos.get(j);
                try {
                    SimilarityResult r = calcularPar(sA, sB,
                        dataset.get(sA), dataset.get(sB));
                    resultados.add(r);
                    contador++;
                    if (contador % 50 == 0) {
                        System.out.printf("  %d/%d pares completados...%n", contador, total);
                    }
                } catch (Exception e) {
                    System.err.printf("  Error al comparar %s vs %s: %s%n",
                        sA, sB, e.getMessage());
                }
            }
        }

        System.out.printf("Similitud calculada para %d pares.%n", resultados.size());
        return resultados;
    }

    /** Guarda todos los resultados en CSV y la matriz de Pearson. */
    public void guardarResultados(List<SimilarityResult> resultados,
                                   Map<String, List<PriceRecord>> dataset) throws IOException {
        Files.createDirectories(Paths.get("data"));
        guardarCsvResultados(resultados);
        guardarMatrizPearson(resultados, new ArrayList<>(dataset.keySet()));
    }

    /** Imprime las 5 parejas más similares y las 5 más distintas (por Pearson). */
    public void imprimirResumen(List<SimilarityResult> resultados) {
        if (resultados.isEmpty()) return;

        List<SimilarityResult> ordenados = new ArrayList<>(resultados);
        ordenados.sort((a, b) -> Double.compare(b.getPearson(), a.getPearson()));

        System.out.println("\n" + "=".repeat(80));
        System.out.println("ANÁLISIS DE SIMILITUD — R2");
        System.out.println("=".repeat(80));
        System.out.printf("%-8s %-8s %10s %10s %12s %10s%n",
            "ActivoA", "ActivoB", "Euclid.", "Pearson", "DTW", "Coseno");
        System.out.println("-".repeat(80));

        System.out.println("\n TOP 5 — Pares más correlacionados:");
        for (int i = 0; i < Math.min(5, ordenados.size()); i++) {
            System.out.println("  " + ordenados.get(i));
        }

        System.out.println("\n BOTTOM 5 — Pares menos correlacionados:");
        int start = Math.max(0, ordenados.size() - 5);
        for (int i = start; i < ordenados.size(); i++) {
            System.out.println("  " + ordenados.get(i));
        }

        System.out.println("\n" + "=".repeat(80));
        double pearsonPromedio = resultados.stream()
            .mapToDouble(SimilarityResult::getPearson).average().orElse(0);
        System.out.printf("Correlación Pearson promedio del portafolio: %.4f%n", pearsonPromedio);
    }

    // ── Lógica interna de cálculo ─────────────────────────────────────────────

    private SimilarityResult calcularPar(String sA, String sB,
                                          List<PriceRecord> listA,
                                          List<PriceRecord> listB) {
        // Paso 1: alinear por fecha (intersección de fechas comunes)
        double[][] alineados = alinearPorFecha(listA, listB);
        double[] preciosA = alineados[0];
        double[] preciosB = alineados[1];
        int n = preciosA.length;

        if (n < 2) {
            throw new IllegalStateException(
                "Insuficientes datos alineados para " + sA + " vs " + sB +
                " (" + n + " días comunes)");
        }

        // Paso 2: calcular retornos diarios a partir de precios alineados
        // r_t = (close_t - close_{t-1}) / close_{t-1}
        double[] retornosA = calcularRetornos(preciosA);
        double[] retornosB = calcularRetornos(preciosB);

        // Paso 3: ejecutar los 4 algoritmos
        double distEuclidiana = euclidean.calcularDistancia(preciosA, preciosB);
        double pearsonR       = pearson.calcular(retornosA, retornosB);
        double dtwDist        = dtw.calcular(retornosA, retornosB);
        double cosineS        = cosine.calcular(retornosA, retornosB);

        return new SimilarityResult(sA, sB, n,
            distEuclidiana, pearsonR, dtwDist, cosineS);
    }

    // ── Preparación de datos ──────────────────────────────────────────────────

    /**
     * Encuentra las fechas comunes entre dos listas y devuelve los precios
     * de cierre en el mismo orden temporal.
     *
     * @return double[2][n]: [0] = precios A, [1] = precios B
     */
    private double[][] alinearPorFecha(List<PriceRecord> listA, List<PriceRecord> listB) {
        // Construir mapas fecha → precio para búsqueda O(1)
        Map<LocalDate, Double> mapaA = new TreeMap<>();
        Map<LocalDate, Double> mapaB = new TreeMap<>();

        for (PriceRecord r : listA) mapaA.put(r.getFecha(), r.getClose());
        for (PriceRecord r : listB) mapaB.put(r.getFecha(), r.getClose());

        // Intersección de fechas → ordenada por TreeMap
        Set<LocalDate> fechasComunes = new TreeSet<>(mapaA.keySet());
        fechasComunes.retainAll(mapaB.keySet());

        double[] preciosA = new double[fechasComunes.size()];
        double[] preciosB = new double[fechasComunes.size()];
        int i = 0;
        for (LocalDate fecha : fechasComunes) {
            preciosA[i] = mapaA.get(fecha);
            preciosB[i] = mapaB.get(fecha);
            i++;
        }
        return new double[][] {preciosA, preciosB};
    }

    /**
     * Calcula retornos diarios: r_t = (p_t - p_{t-1}) / p_{t-1}
     * El arreglo resultante tiene longitud n-1.
     */
    private double[] calcularRetornos(double[] precios) {
        double[] retornos = new double[precios.length - 1];
        for (int i = 1; i < precios.length; i++) {
            if (precios[i - 1] == 0) {
                retornos[i - 1] = 0.0;
            } else {
                retornos[i - 1] = (precios[i] - precios[i - 1]) / precios[i - 1];
            }
        }
        return retornos;
    }

    // ── Persistencia ─────────────────────────────────────────────────────────

    private void guardarCsvResultados(List<SimilarityResult> resultados) throws IOException {
        String archivo = "data/similarity_results.csv";
        try (BufferedWriter w = new BufferedWriter(new FileWriter(archivo))) {
            w.write("simboloA,simboloB,nObservaciones," +
                    "similitudEuclidiana,pearson,dtwDistancia,coseno");
            w.newLine();
            for (SimilarityResult r : resultados) {
                w.write(r.toCsvLine());
                w.newLine();
            }
        }
        System.out.println("Resultados guardados: " + archivo);
    }

    /**
     * Guarda la matriz de correlación de Pearson (n×n) como CSV.
     * Usada por el heatmap del dashboard (R4).
     */
    private void guardarMatrizPearson(List<SimilarityResult> resultados,
                                       List<String> simbolos) throws IOException {
        // Índice símbolo → posición
        Map<String, Integer> idx = new LinkedHashMap<>();
        for (int i = 0; i < simbolos.size(); i++) idx.put(simbolos.get(i), i);

        int n = simbolos.size();
        double[][] matriz = new double[n][n];

        // Diagonal = correlación consigo mismo = 1.0
        for (int i = 0; i < n; i++) matriz[i][i] = 1.0;

        // Llenar con los resultados calculados (la matriz es simétrica)
        for (SimilarityResult r : resultados) {
            Integer i = idx.get(r.getSimboloA());
            Integer j = idx.get(r.getSimboloB());
            if (i != null && j != null) {
                matriz[i][j] = r.getPearson();
                matriz[j][i] = r.getPearson();
            }
        }

        String archivo = "data/pearson_matrix.csv";
        try (BufferedWriter w = new BufferedWriter(new FileWriter(archivo))) {
            // Encabezado
            w.write("simbolo," + String.join(",", simbolos));
            w.newLine();
            // Filas
            for (int i = 0; i < n; i++) {
                StringBuilder sb = new StringBuilder(simbolos.get(i));
                for (int j = 0; j < n; j++) {
                    sb.append(String.format(java.util.Locale.US, ",%.4f", matriz[i][j]));
                }
                w.write(sb.toString());
                w.newLine();
            }
        }
        System.out.println("Matriz de correlación guardada: " + archivo);
    }
}
