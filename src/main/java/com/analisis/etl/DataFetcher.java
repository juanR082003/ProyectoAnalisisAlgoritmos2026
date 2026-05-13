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
 * Responsable de descargar datos históricos desde la API de Twelve Data.
 *
 * FLUJO DE UNA DESCARGA:
 *   1. Se construye la URL con el símbolo, fechas y API key.
 *   2. Se envía una petición HTTP GET con java.net.http.HttpClient (sin librerías externas).
 *   3. Se recibe el cuerpo de la respuesta como texto CSV.
 *   4. Si hay error (código HTTP ≠ 200 o respuesta JSON de error), se lanza excepción.
 *   5. El CSV resultante se pasa a DataParser para convertirlo en objetos PriceRecord.
 *
 * CONTROL DE TASA (rate limiting):
 *   Twelve Data permite 8 peticiones por minuto en el plan gratuito.
 *   Se implementa una pausa de 8 segundos entre peticiones para no superar el límite.
 *   La primera petición no tiene pausa para no retardar el arranque innecesariamente.
 *
 * URL DE EJEMPLO:
 *   https://api.twelvedata.com/time_series?symbol=voo.us&interval=1day
 *     &outputsize=5000&start_date=2021-05-11&end_date=2026-05-11&format=CSV&apikey=XXXX
 */
@Component
public class DataFetcher {

    /* URL base de la API de Twelve Data para series de tiempo */
    private static final String TD_URL   = "https://api.twelvedata.com/time_series";

    /* Cabecera User-Agent que simula un navegador real (algunos servidores filtran bots) */
    private static final String UA       = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)";

    /* Pausa entre peticiones en milisegundos: 8 000 ms = 8 s → ≈ 7.5 req/min (límite: 8/min) */
    private static final long   PAUSA_MS = 8_000;

    /* Clave de API inyectada desde application.properties */
    private final String     apiKey;

    /* Cliente HTTP reutilizable para todas las peticiones */
    private final HttpClient httpClient;

    /* Bandera para omitir la pausa en la primera petición */
    private boolean primeraLlamada = true;

    /**
     * Constructor: recibe la API key de application.properties mediante @Value.
     * Si la clave no está configurada, se lanza excepción con instrucciones claras.
     *
     * @param apiKey clave de Twelve Data definida en application.properties
     */
    public DataFetcher(@Value("${twelvedata.api.key}") String apiKey) {
        // Validar que la clave fue configurada correctamente
        if (apiKey.equals("YOUR_FREE_API_KEY_HERE") || apiKey.isBlank()) {
            throw new IllegalStateException(
                "\n\n*** Falta la API key de Twelve Data ***\n" +
                "1. Ve a: https://twelvedata.com/pricing  (plan Free)\n" +
                "2. Regístrate con tu email\n" +
                "3. Copia tu clave desde: https://twelvedata.com/account/api-keys\n" +
                "4. Reemplaza YOUR_FREE_API_KEY_HERE en application.properties\n");
        }
        this.apiKey = apiKey;

        /* Crear el cliente HTTP con timeout de 30 segundos por conexión */
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .build();
    }

    /**
     * Descarga el historial de precios de un activo en formato CSV.
     *
     * @param simbolo    ticker en formato Twelve Data (ej: "VOO.US", "EC.US")
     * @param inicioUnix timestamp Unix del inicio del período (segundos desde 1970)
     * @param finUnix    timestamp Unix del fin del período
     * @return cuerpo CSV como String (será parseado por DataParser)
     * @throws Exception si falla la conexión, el símbolo no existe, o se alcanza el límite de API
     */
    public String descargarDatos(String simbolo, long inicioUnix, long finUnix) throws Exception {
        // Respetar el límite de tasa: pausar entre peticiones (excepto la primera)
        if (!primeraLlamada) {
            System.out.printf("  [%s] Esperando %d s (límite de tasa de Twelve Data)...%n",
                simbolo, PAUSA_MS / 1000);
            Thread.sleep(PAUSA_MS);
        }
        primeraLlamada = false;

        // Convertir timestamps Unix a fechas legibles para la URL
        LocalDate inicio = Instant.ofEpochSecond(inicioUnix).atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate fin    = Instant.ofEpochSecond(finUnix).atZone(ZoneOffset.UTC).toLocalDate();

        /*
         * Construir la URL manualmente con todos los parámetros.
         * Se usa URLEncoder para símbolos que pudieran contener caracteres especiales.
         * format=CSV le indica a Twelve Data que devuelva texto CSV en lugar de JSON.
         */
        String url = TD_URL
            + "?symbol="     + URLEncoder.encode(simbolo, StandardCharsets.UTF_8)
            + "&interval=1day"       // granularidad: un registro por día hábil
            + "&outputsize=5000"     // máximo de registros (cubre 20+ años)
            + "&start_date="  + inicio   // fecha de inicio en formato YYYY-MM-DD
            + "&end_date="    + fin       // fecha de fin en formato YYYY-MM-DD
            + "&format=CSV"          // respuesta en formato CSV, no JSON
            + "&apikey="      + apiKey;

        // Construir la petición HTTP con cabeceras similares a un navegador real
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .header("User-Agent", UA)
            .header("Accept", "text/csv, text/plain, */*")
            .GET()
            .build();

        // Enviar la petición y recibir la respuesta completa
        HttpResponse<String> response =
            httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        // Verificar que el servidor respondió con éxito (código 200)
        if (response.statusCode() != 200) {
            throw new RuntimeException(
                "HTTP " + response.statusCode() + " para '" + simbolo + "'");
        }

        String cuerpo = response.body().trim();

        /*
         * Twelve Data devuelve JSON en lugar de CSV cuando ocurre un error:
         *   - "Thank you for using Alpha Vantage" → límite diario alcanzado
         *   - {"code": 404, "message": "..."} → símbolo no encontrado
         * Detectamos JSON por el carácter inicial '{' o '['.
         */
        if (cuerpo.startsWith("{") || cuerpo.startsWith("[")) {
            String msg = extraerMensajeJson(cuerpo);
            throw new RuntimeException("Error de Twelve Data para '" + simbolo + "': " + msg);
        }

        // Verificar que el CSV tiene al menos una fila de datos (encabezado + 1 fila)
        if (cuerpo.isEmpty() || cuerpo.lines().count() < 2) {
            throw new RuntimeException("Sin datos para símbolo '" + simbolo + "'");
        }

        return cuerpo;
    }

    /**
     * Extrae el campo "message" de un JSON de error de Twelve Data
     * sin usar librerías externas (búsqueda de cadena simple).
     *
     * @param json cadena JSON de error
     * @return mensaje de error extraído, o fragmento del JSON si no se encuentra
     */
    private String extraerMensajeJson(String json) {
        // Buscar la clave "message" en el JSON y extraer su valor
        int idx = json.toLowerCase().indexOf("\"message\"");
        if (idx >= 0) {
            int inicio = json.indexOf("\"", idx + 9) + 1;
            int fin    = json.indexOf("\"", inicio);
            if (inicio > 0 && fin > inicio) {
                return json.substring(inicio, fin);
            }
        }
        // Si no encontramos "message", devolver los primeros 200 caracteres del JSON
        return json.substring(0, Math.min(200, json.length()));
    }
}
