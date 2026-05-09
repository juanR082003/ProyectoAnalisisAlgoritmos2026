package com.analisis.etl;

import com.analisis.model.PriceRecord;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Parsea respuestas CSV de Twelve Data (time_series, formato daily).
 *
 * Formato Twelve Data (6 columnas):
 *   datetime,open,high,low,close,volume
 *   2025-05-05,591.00,592.15,585.00,591.93,49266327
 *
 * El separador se detecta automáticamente (coma o punto y coma).
 * Los datos llegan en orden descendente; DataCleaner los ordena por fecha.
 */
@Component
public class DataParser {

    public List<PriceRecord> parsearCsv(String simbolo, String csvRespuesta) {
        List<PriceRecord> registros = new ArrayList<>();

        if (csvRespuesta == null || csvRespuesta.isBlank()) {
            System.err.println("  [" + simbolo + "] Respuesta vacía");
            return registros;
        }

        String[] lineas = csvRespuesta.split("\n");

        if (lineas.length < 2) {
            System.err.println("  [" + simbolo + "] CSV sin filas de datos");
            return registros;
        }

        // Auto-detectar separador (Twelve Data usa coma, otros podrían usar punto y coma)
        String encabezado = lineas[0].trim();
        String sep = encabezado.contains(";") ? ";" : ",";

        // Validar que la primera columna sea una fecha
        String primeraCol = encabezado.split(sep)[0].trim().toLowerCase();
        if (!primeraCol.equals("datetime") && !primeraCol.equals("timestamp")
                && !primeraCol.equals("date")) {
            System.err.println("  [" + simbolo + "] Encabezado inesperado: " + encabezado);
            return registros;
        }

        int lineasOmitidas = 0;

        for (int i = 1; i < lineas.length; i++) {
            String linea = lineas[i].trim();
            if (linea.isEmpty()) continue;

            String[] campos = linea.split(sep, -1);

            // Mínimo: datetime, open, high, low, close (5 cols); volume es opcional
            if (campos.length < 5) {
                lineasOmitidas++;
                continue;
            }

            try {
                LocalDate fecha = LocalDate.parse(campos[0].trim());

                if (esNulo(campos[1]) || esNulo(campos[4])) {
                    lineasOmitidas++;
                    continue;
                }

                double open     = Double.parseDouble(campos[1].trim());
                double high     = esNulo(campos[2]) ? open  : Double.parseDouble(campos[2].trim());
                double low      = esNulo(campos[3]) ? open  : Double.parseDouble(campos[3].trim());
                double close    = Double.parseDouble(campos[4].trim());
                double adjClose = close; // Twelve Data free no provee Adj Close en CSV
                long   volumen  = (campos.length < 6 || esNulo(campos[5]))
                                  ? 0L : (long) Double.parseDouble(campos[5].trim());

                registros.add(new PriceRecord(
                    simbolo, fecha, open, high, low, close, adjClose, volumen));

            } catch (DateTimeParseException | NumberFormatException e) {
                lineasOmitidas++;
            }
        }

        if (lineasOmitidas > 0) {
            System.out.printf("  [%s] %d línea(s) omitidas al parsear%n", simbolo, lineasOmitidas);
        }

        return registros;
    }

    private boolean esNulo(String campo) {
        return campo == null
            || campo.trim().isEmpty()
            || campo.trim().equalsIgnoreCase("null")
            || campo.trim().equalsIgnoreCase("N/D")
            || campo.trim().equalsIgnoreCase("NA");
    }
}
