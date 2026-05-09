package com.analisis.etl;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * Descarga datos históricos desde Twelve Data mediante peticiones HTTP directas.
 *
 * Endpoint:
 *   GET https://api.twelvedata.com/time_series
 *       ?symbol={sym}&interval=1day&outputsize=5000
 *       &start_date=YYYY-MM-DD&end_date=YYYY-MM-DD
 *       &format=CSV&apikey={clave}
 *
 * Formato de respuesta CSV (6 columnas, separador automático , o ;):
 *   datetime,open,high,low,close,volume
 *   2025-05-05,591.00,592.15,585.00,591.93,49266327
 *   ...  (orden descendente — más reciente primero)
 *
 * Límites plan gratuito: 800 req/día · 8 req/minuto.
 * Se pausan 8 s entre llamadas para quedar dentro del límite por minuto.
 *
 * Clave gratuita: https://twelvedata.com/pricing → Free
 */
@Component
public class DataFetcher {

    private static final String TD_URL  = "https://api.twelvedata.com/time_series";
    private static final String UA      = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)";
    private static final long   PAUSA_MS = 8_000; // 8 s → 7.5 req/min  (límite: 8/min)

    private final String     apiKey;
    private final HttpClient httpClient;
    private boolean primeraLlamada = true;

    public DataFetcher(@Value("${twelvedata.api.key}") String apiKey) {
        if (apiKey.equals("YOUR_FREE_API_KEY_HERE") || apiKey.isBlank()) {
            throw new IllegalStateException(
                "\n\n*** Falta la API key de Twelve Data ***\n" +
                "1. Ve a: https://twelvedata.com/pricing  (plan Free)\n" +
                "2. Regístrate con tu email\n" +
                "3. Copia tu clave desde: https://twelvedata.com/account/api-keys\n" +
                "4. Reemplaza YOUR_FREE_API_KEY_HERE en application.properties\n");
        }
        this.apiKey = apiKey;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .build();
    }

    /**
     * @param simbolo    ticker estándar (ej: "EC", "VOO", "SPY")
     * @param inicioUnix timestamp Unix de inicio del período
     * @param finUnix    timestamp Unix de fin del período
     * @return cuerpo CSV de Twelve Data
     */
    public String descargarDatos(String simbolo, long inicioUnix, long finUnix) throws Exception {
        if (!primeraLlamada) {
            System.out.printf("  [%s] Esperando %d s (límite de tasa)...%n",
                simbolo, PAUSA_MS / 1000);
            Thread.sleep(PAUSA_MS);
        }
        primeraLlamada = false;

        LocalDate inicio = Instant.ofEpochSecond(inicioUnix).atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate fin    = Instant.ofEpochSecond(finUnix).atZone(ZoneOffset.UTC).toLocalDate();

        String url = TD_URL
            + "?symbol="     + URLEncoder.encode(simbolo, StandardCharsets.UTF_8)
            + "&interval=1day"
            + "&outputsize=5000"
            + "&start_date="  + inicio
            + "&end_date="    + fin
            + "&format=CSV"
            + "&apikey="      + apiKey;

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .header("User-Agent", UA)
            .header("Accept", "text/csv, text/plain, */*")
            .GET()
            .build();

        HttpResponse<String> response =
            httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            throw new RuntimeException(
                "HTTP " + response.statusCode() + " para '" + simbolo + "'");
        }

        String cuerpo = response.body().trim();

        // Twelve Data devuelve JSON cuando hay un error (símbolo no encontrado, límite, etc.)
        if (cuerpo.startsWith("{") || cuerpo.startsWith("[")) {
            // Intentar extraer el mensaje de error del JSON manualmente
            String msg = extraerMensajeJson(cuerpo);
            throw new RuntimeException("Twelve Data error para '" + simbolo + "': " + msg);
        }

        if (cuerpo.isEmpty() || cuerpo.lines().count() < 2) {
            throw new RuntimeException("Sin datos para símbolo '" + simbolo + "'");
        }

        return cuerpo;
    }

    // Extrae el campo "message" o "code" del JSON de error sin librería externa
    private String extraerMensajeJson(String json) {
        String lower = json.toLowerCase();
        // Buscar "message":"..."
        int idx = lower.indexOf("\"message\"");
        if (idx >= 0) {
            int start = json.indexOf("\"", idx + 9) + 1;
            int end   = json.indexOf("\"", start);
            if (start > 0 && end > start) {
                return json.substring(start, end);
            }
        }
        return json.substring(0, Math.min(200, json.length()));
    }
}
