package com.analisis.etl;

import com.analisis.model.PriceRecord;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Convierte la respuesta CSV de Twelve Data en una lista de objetos PriceRecord.
 *
 * FORMATO CSV DE TWELVE DATA (6 columnas, separadas por coma):
 *   datetime,open,high,low,close,volume
 *   2025-05-05,591.00,592.15,585.00,591.93,49266327
 *   2025-05-02,589.10,591.80,588.00,590.45,52100000
 *   ...
 *
 * NOTA IMPORTANTE: Twelve Data entrega los datos en orden DESCENDENTE
 * (el registro más reciente aparece primero). DataCleaner se encarga de
 * ordenarlos cronológicamente después.
 *
 * MANEJO DE DATOS NULOS:
 *   - Open y Close son obligatorios: si son nulos, se descarta la fila completa.
 *   - High y Low nulos → se sustituyen por el valor de Open (fallback conservador).
 *   - Volume nulo → se registra como 0.
 *   Twelve Data puede devolver "null", cadena vacía o "NA" para campos sin valor.
 */
@Component
public class DataParser {

    /**
     * Parsea el CSV de Twelve Data para un activo y devuelve la lista de registros.
     *
     * @param simbolo      identificador del activo (para mensajes de diagnóstico)
     * @param csvRespuesta texto CSV completo recibido de la API
     * @return lista de PriceRecord con los datos parseados (puede estar vacía)
     */
    public List<PriceRecord> parsearCsv(String simbolo, String csvRespuesta) {
        List<PriceRecord> registros = new ArrayList<>();

        // Verificar que la respuesta no esté vacía
        if (csvRespuesta == null || csvRespuesta.isBlank()) {
            System.err.println("  [" + simbolo + "] Respuesta vacía del servidor");
            return registros;
        }

        // Dividir el CSV en líneas
        String[] lineas = csvRespuesta.split("\n");

        // Necesitamos al menos el encabezado más una fila de datos
        if (lineas.length < 2) {
            System.err.println("  [" + simbolo + "] CSV sin filas de datos");
            return registros;
        }

        /*
         * Auto-detectar el separador: Twelve Data usa coma, pero algunos
         * formatos CSV alternativos usan punto y coma. Se revisa el encabezado.
         */
        String encabezado = lineas[0].trim();
        String sep = encabezado.contains(";") ? ";" : ",";

        /*
         * Verificar que la primera columna del encabezado sea una fecha.
         * Twelve Data usa "datetime"; otros formatos pueden usar "Date" o "timestamp".
         */
        String primeraCol = encabezado.split(sep)[0].trim().toLowerCase();
        if (!primeraCol.equals("datetime") && !primeraCol.equals("timestamp")
                && !primeraCol.equals("date")) {
            System.err.println("  [" + simbolo + "] Encabezado inesperado: " + encabezado);
            return registros;
        }

        int lineasOmitidas = 0;

        // Iterar desde la línea 1 (la línea 0 es el encabezado, se omite)
        for (int i = 1; i < lineas.length; i++) {
            String linea = lineas[i].trim();
            if (linea.isEmpty()) continue;

            // Dividir la línea por el separador detectado
            // El parámetro -1 preserva campos vacíos al final de la línea
            String[] campos = linea.split(sep, -1);

            // Necesitamos al menos: datetime, open, high, low, close (5 campos mínimo)
            if (campos.length < 5) {
                lineasOmitidas++;
                continue;
            }

            try {
                // Campo 0: fecha en formato ISO (YYYY-MM-DD)
                LocalDate fecha = LocalDate.parse(campos[0].trim());

                /* Open y Close son obligatorios para cualquier análisis financiero.
                 * Sin estos dos valores no podemos calcular retornos ni volatilidad. */
                if (esNulo(campos[1]) || esNulo(campos[4])) {
                    lineasOmitidas++;
                    continue;
                }

                double open     = Double.parseDouble(campos[1].trim());
                // High nulo → usar Open como fallback (el precio no subió del open)
                double high     = esNulo(campos[2]) ? open  : Double.parseDouble(campos[2].trim());
                // Low nulo → usar Open como fallback (el precio no bajó del open)
                double low      = esNulo(campos[3]) ? open  : Double.parseDouble(campos[3].trim());
                double close    = Double.parseDouble(campos[4].trim());
                // Twelve Data no provee Adj Close en el CSV gratuito → usar Close
                double adjClose = close;
                // Volume puede estar en campo 5 o estar ausente
                long   volumen  = (campos.length < 6 || esNulo(campos[5]))
                                  ? 0L : (long) Double.parseDouble(campos[5].trim());

                registros.add(new PriceRecord(
                    simbolo, fecha, open, high, low, close, adjClose, volumen));

            } catch (DateTimeParseException | NumberFormatException e) {
                // Línea con formato inválido → omitir y continuar con las siguientes
                lineasOmitidas++;
            }
        }

        if (lineasOmitidas > 0) {
            System.out.printf("  [%s] %d línea(s) omitidas durante el parsing%n",
                simbolo, lineasOmitidas);
        }

        return registros;
    }

    /**
     * Verifica si un campo del CSV es nulo o vacío.
     * Twelve Data puede representar valores ausentes de varias formas.
     */
    private boolean esNulo(String campo) {
        return campo == null
            || campo.trim().isEmpty()
            || campo.trim().equalsIgnoreCase("null")
            || campo.trim().equalsIgnoreCase("N/D")
            || campo.trim().equalsIgnoreCase("NA");
    }
}
