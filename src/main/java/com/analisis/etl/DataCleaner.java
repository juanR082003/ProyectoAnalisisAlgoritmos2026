package com.analisis.etl;

import com.analisis.model.PriceRecord;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Limpieza y preparación del dataset.
 *
 * Algoritmos implementados:
 *
 * 1. ELIMINACIÓN DE DUPLICADOS
 *    Si una misma fecha aparece más de una vez, se conserva el último registro.
 *    Complejidad: O(n)
 *
 * 2. DETECCIÓN DE OUTLIERS
 *    Se calcula el retorno diario entre registros consecutivos.
 *    Si |retorno| > UMBRAL_OUTLIER (50%), el registro se marca como modificado.
 *    No se elimina — puede corresponder a un evento real (split, dividendo extraordinario).
 *    Complejidad: O(n)
 *
 * 3. RELLENO DE GAPS (forward-fill)
 *    Si entre dos registros consecutivos hay más de 1 día calendario (y ≤ MAX_DIAS_GAP),
 *    se insertan registros sintéticos copiando los valores del último registro conocido.
 *    Los fines de semana se omiten (no son días hábiles).
 *    Complejidad: O(n * MAX_DIAS_GAP) ≈ O(n)
 *
 * 4. ALINEACIÓN DE DATASETS
 *    Se determina el rango de fechas común a todos los activos (intersección de inicio/fin),
 *    y se filtra cada serie para que todas tengan el mismo rango temporal.
 *    Complejidad: O(A * n) donde A = número de activos, n = registros por activo
 */
@Component
public class DataCleaner {

    private static final double UMBRAL_OUTLIER  = 0.50; // 50 % de retorno en un día
    private static final int    MAX_DIAS_GAP    = 5;    // máximo de días a rellenar

    // ── Pipeline principal de limpieza ────────────────────────────────────────

    public List<PriceRecord> limpiar(List<PriceRecord> registros) {
        if (registros.isEmpty()) return registros;

        String simbolo       = registros.get(0).getSimbolo();
        int    totalOriginal = registros.size();

        // 1. Ordenar por fecha ascendente
        registros.sort(Comparator.comparing(PriceRecord::getFecha));

        // 2. Eliminar duplicados
        List<PriceRecord> sinDuplicados = eliminarDuplicados(registros);
        int duplicados = totalOriginal - sinDuplicados.size();

        // 3. Marcar outliers
        int outliers = marcarOutliers(sinDuplicados);

        // 4. Rellenar gaps pequeños con forward-fill
        List<PriceRecord> completos = rellenarGaps(sinDuplicados);
        long rellenados = completos.stream()
            .filter(r -> r.isModificado() && r.getVolumen() == 0)
            .count();

        System.out.printf(
            "  [%s] total=%d | duplicados=%d | outliers=%d | rellenados=%d | final=%d%n",
            simbolo, totalOriginal, duplicados, outliers, rellenados, completos.size());

        return completos;
    }

    // ── Algoritmo 1: Eliminación de duplicados ────────────────────────────────

    private List<PriceRecord> eliminarDuplicados(List<PriceRecord> registros) {
        // LinkedHashMap preserva el orden de inserción
        Map<LocalDate, PriceRecord> mapa = new LinkedHashMap<>();
        for (PriceRecord r : registros) {
            mapa.put(r.getFecha(), r); // registros más recientes sobreescriben
        }
        return new ArrayList<>(mapa.values());
    }

    // ── Algoritmo 2: Detección de outliers ───────────────────────────────────

    private int marcarOutliers(List<PriceRecord> registros) {
        int count = 0;
        for (int i = 1; i < registros.size(); i++) {
            double retorno = registros.get(i).getRetornoDiario(registros.get(i - 1));
            if (Math.abs(retorno) > UMBRAL_OUTLIER) {
                registros.get(i).setModificado(true);
                System.out.printf(
                    "    OUTLIER %s %s → retorno=%.1f%%%n",
                    registros.get(i).getSimbolo(),
                    registros.get(i).getFecha(),
                    retorno * 100);
                count++;
            }
        }
        return count;
    }

    // ── Algoritmo 3: Forward-fill de gaps ────────────────────────────────────

    private List<PriceRecord> rellenarGaps(List<PriceRecord> registros) {
        List<PriceRecord> resultado = new ArrayList<>();

        for (int i = 0; i < registros.size(); i++) {
            resultado.add(registros.get(i));

            if (i == registros.size() - 1) break;

            LocalDate actual    = registros.get(i).getFecha();
            LocalDate siguiente = registros.get(i + 1).getFecha();
            long diasEntre = ChronoUnit.DAYS.between(actual, siguiente);

            if (diasEntre > 1 && diasEntre <= MAX_DIAS_GAP) {
                PriceRecord base = registros.get(i);
                for (long d = 1; d < diasEntre; d++) {
                    LocalDate fechaRelleno = actual.plusDays(d);
                    // Omitir sábado y domingo
                    if (fechaRelleno.getDayOfWeek() == DayOfWeek.SATURDAY
                     || fechaRelleno.getDayOfWeek() == DayOfWeek.SUNDAY) {
                        continue;
                    }
                    // Forward-fill: copiar valores del último registro real
                    PriceRecord sintetico = new PriceRecord(
                        base.getSimbolo(), fechaRelleno,
                        base.getOpen(), base.getHigh(), base.getLow(),
                        base.getClose(), base.getAdjClose(), 0L
                    );
                    sintetico.setModificado(true);
                    resultado.add(sintetico);
                }
            } else if (diasEntre > MAX_DIAS_GAP) {
                System.out.printf(
                    "    GAP GRANDE %s: %d días entre %s y %s (no rellenado)%n",
                    registros.get(i).getSimbolo(), diasEntre, actual, siguiente);
            }
        }

        resultado.sort(Comparator.comparing(PriceRecord::getFecha));
        return resultado;
    }

    // ── Algoritmo 4: Alineación de datasets ──────────────────────────────────

    /**
     * Recorta todos los activos al rango de fechas común (intersección).
     * Garantiza que el dataset unificado tenga el mismo período para todos.
     */
    public Map<String, List<PriceRecord>> alinearDatasets(Map<String, List<PriceRecord>> datos) {
        if (datos.isEmpty()) return datos;

        LocalDate inicioComun = LocalDate.MIN;
        LocalDate finComun    = LocalDate.MAX;

        for (List<PriceRecord> registros : datos.values()) {
            if (registros.isEmpty()) continue;
            LocalDate inicio = registros.get(0).getFecha();
            LocalDate fin    = registros.get(registros.size() - 1).getFecha();
            if (inicio.isAfter(inicioComun)) inicioComun = inicio;
            if (fin.isBefore(finComun))      finComun    = fin;
        }

        LocalDate inicio = inicioComun;
        LocalDate fin    = finComun;

        System.out.printf("Rango común de fechas: %s → %s%n", inicio, fin);

        Map<String, List<PriceRecord>> alineados = new LinkedHashMap<>();
        for (Map.Entry<String, List<PriceRecord>> entry : datos.entrySet()) {
            List<PriceRecord> filtrados = entry.getValue().stream()
                .filter(r -> !r.getFecha().isBefore(inicio) && !r.getFecha().isAfter(fin))
                .collect(Collectors.toList());
            if (!filtrados.isEmpty()) {
                alineados.put(entry.getKey(), filtrados);
            }
        }

        return alineados;
    }
}
