# Proyecto Final — Análisis de Algoritmos 2026-1
**Universidad del Quindío — Ingeniería de Sistemas y Computación**

---

## Tabla de contenido
1. Introducción
2. Arquitectura del sistema
3. Requerimiento 1 — ETL
4. Requerimiento 2 — Similitud de series de tiempo *(pendiente)*
5. Requerimiento 3 — Patrones y volatilidad *(pendiente)*
6. Requerimiento 4 — Dashboard visual *(pendiente)*
7. Requerimiento 5 — Despliegue *(pendiente)*
8. **Sección IA — Uso de Inteligencia Artificial Generativa**

---

## 1. Introducción

Este proyecto aplica algoritmos clásicos y técnicas de análisis de series temporales sobre datos financieros reales de activos listados en el mercado estadounidense (NYSE/NASDAQ), incluyendo empresas colombianas que cotizan como ADRs y ETFs globales relevantes para el inversor colombiano.

El sistema fue implementado en **Java 17** con **Spring Boot 3.2**, siguiendo una arquitectura por capas donde cada componente tiene una responsabilidad bien definida. Los datos se obtienen mediante peticiones HTTP explícitas a la API pública de **Twelve Data**, cumpliendo la restricción del proyecto que prohíbe el uso de librerías de alto nivel para la adquisición de datos.

---

## 2. Arquitectura del sistema

```
src/main/java/com/analisis/
│
├── ProyectoApplication.java       ← Punto de entrada (Spring Boot)
│
├── config/
│   └── AssetConfig.java           ← Lista de activos del portafolio
│
├── model/
│   └── PriceRecord.java           ← Modelo de datos (OHLCV)
│
└── etl/
    ├── DataFetcher.java            ← Extracción: HTTP → CSV crudo
    ├── DataParser.java             ← Transformación: CSV → List<PriceRecord>
    ├── DataCleaner.java            ← Transformación: limpieza y alineación
    └── ETLPipeline.java            ← Orquestador del proceso ETL
```

**Tecnologías utilizadas:**
- Java 17 (LTS) + Spring Boot 3.2
- `java.net.http.HttpClient` (Java 11+) para peticiones HTTP
- Parseo manual de CSV sin librerías externas
- Apache Maven como gestor de dependencias

**Portafolio analizado (22 activos):**

| Categoría | Símbolos |
|-----------|----------|
| Empresas colombianas (ADR NYSE) | EC, CIB, AVAL |
| ETFs Latinoamérica | ILF, EWZ, ARGT |
| ETFs índices amplios | VOO, SPY, QQQ, IVV, VTI, DIA, IEMG |
| Renta fija y materias primas | GLD, TLT, EMB |
| ETFs sectoriales | XLF, XLE, XLK, XLV, XLY, XLU |

---

## 3. Requerimiento 1 — ETL (Extracción, Transformación y Carga)

### 3.1 Descripción general

El proceso ETL descarga automáticamente 5 años de datos históricos diarios para los 22 activos del portafolio, los limpia y los consolida en un dataset unificado. El proceso es completamente reproducible: cualquier evaluador puede ejecutar el sistema desde cero y obtener resultados equivalentes.

**Flujo de ejecución:**

```
Para cada activo:
  1. ¿Existe data/{SIMBOLO}.csv?
       SÍ → cargar desde caché (0 peticiones API)
       NO → descargar desde Twelve Data API
  2. Parsear CSV línea por línea
  3. Filtrar al período de 5 años
  4. Limpiar: deduplicar → detectar outliers → forward-fill
  5. Guardar CSV individual en data/

Al finalizar todos:
  6. Alinear datasets al rango de fechas común
  7. Guardar data/unified_dataset.csv
```

### 3.2 Fuente de datos: Twelve Data API

**Endpoint utilizado:**
```
GET https://api.twelvedata.com/time_series
    ?symbol={simbolo}
    &interval=1day
    &outputsize=5000
    &start_date=YYYY-MM-DD
    &end_date=YYYY-MM-DD
    &format=CSV
    &apikey={clave}
```

**Formato de respuesta (CSV, 6 columnas):**
```
datetime,open,high,low,close,volume
2025-05-05,591.00,592.15,585.00,591.93,49266327
2025-05-02,589.10,591.80,588.00,590.45,52100000
...
```

Los datos llegan en orden descendente (más reciente primero). El módulo de limpieza los reordena por fecha.

La implementación cumple explícitamente los requisitos del proyecto:
- Construcción manual de la URL de consulta
- Manejo de errores HTTP (códigos 4xx/5xx)
- Parseo manual de la respuesta CSV
- Almacenamiento de los datos procesados

### 3.3 Extracción — `DataFetcher.java`

```java
// Construcción explícita de la URL de petición
String url = TD_URL
    + "?symbol="    + URLEncoder.encode(simbolo, StandardCharsets.UTF_8)
    + "&interval=1day"
    + "&outputsize=5000"
    + "&start_date=" + inicio        // LocalDate → "YYYY-MM-DD"
    + "&end_date="   + fin
    + "&format=CSV"
    + "&apikey="    + apiKey;

// Petición HTTP directa con java.net.http.HttpClient
HttpResponse<String> response =
    httpClient.send(request, HttpResponse.BodyHandlers.ofString());
```

**Manejo de errores:**
- HTTP ≠ 200 → `RuntimeException` con código y símbolo
- Respuesta JSON (error de API) → parseo manual del campo `"message"` y excepción
- Respuesta vacía → excepción informativa

**Control de tasa (rate limiting):**
Se aplica una pausa de 8 segundos entre peticiones para respetar el límite de 8 req/min del plan gratuito. La primera petición no tiene pausa para no retardar innecesariamente el inicio del proceso.

### 3.4 Parseo — `DataParser.java`

El parser recorre el CSV línea por línea. Por cada línea de datos:

1. Detecta el separador automáticamente (coma o punto y coma)
2. Valida que la primera columna sea una fecha válida (`LocalDate.parse`)
3. Verifica que `open` y `close` no sean nulos (obligatorios)
4. Asigna `high = open` y `low = open` si están ausentes (fallback)
5. Asigna `volume = 0` si está ausente

**Tratamiento de valores nulos:**
Twelve Data puede devolver `null`, cadena vacía o `"NA"` para campos sin valor. El método `esNulo()` centraliza esta verificación. Los registros con `open` o `close` nulos se omiten completamente ya que son los campos fundamentales para cualquier análisis posterior.

**Complejidad:** O(n) donde n = número de líneas del CSV.

### 3.5 Limpieza — `DataCleaner.java`

#### Algoritmo 1: Eliminación de duplicados — O(n)

Se utiliza un `LinkedHashMap<LocalDate, PriceRecord>` para detectar y eliminar registros con la misma fecha. Si existen dos registros para la misma fecha, se conserva el último (el más reciente en el CSV, que es el original de Twelve Data sin modificaciones).

```
Entrada:  lista ordenada por fecha con posibles duplicados
Proceso:  recorrer lista → insertar en mapa con fecha como clave
          (las colisiones sobreescriben el valor anterior)
Salida:   lista sin duplicados, preservando orden de inserción
```

**Complejidad temporal:** O(n) — una pasada por la lista  
**Complejidad espacial:** O(n) — el mapa almacena máximo n entradas

#### Algoritmo 2: Detección de outliers — O(n)

Se calcula el **retorno diario** entre registros consecutivos:

$$r_t = \frac{Close_t - Close_{t-1}}{Close_{t-1}}$$

Si $|r_t| > 50\%$, el registro se marca con el flag `modificado = true`. El registro **no se elimina**, ya que un retorno extremo puede corresponder a un evento real (split accionario, dividendo extraordinario, apertura tras suspensión).

```
Para i = 1 hasta n:
    retorno = (close[i] - close[i-1]) / close[i-1]
    si |retorno| > 0.50:
        registros[i].modificado = true
```

**Complejidad temporal:** O(n)  
**Complejidad espacial:** O(1) — solo variables de cálculo

**Justificación del umbral 50%:** Un movimiento diario mayor al 50% es estadísticamente improbable para activos líquidos en condiciones normales de mercado. Los splits típicos son de 2:1 o 3:1 (retornos aparentes del -50% o -67%) y quedan identificados por este mecanismo.

#### Algoritmo 3: Relleno de gaps — Forward-fill — O(n)

Tras la limpieza, pueden existir días hábiles sin registro (festivos locales, suspensión temporal de negociación). Se detectan gaps entre registros consecutivos con más de 1 día calendario de diferencia.

**Estrategia forward-fill:** Se propaga el último valor conocido hacia adelante hasta el siguiente registro disponible, omitiendo sábados y domingos. Solo se rellenan gaps de hasta 5 días calendario.

```
Para i = 0 hasta n-2:
    diasEntre = fecha[i+1] - fecha[i]  (en días calendario)

    si 1 < diasEntre ≤ 5:
        para d = 1 hasta diasEntre-1:
            fechaRelleno = fecha[i] + d días
            si fechaRelleno no es fin de semana:
                insertar registro sintético con valores de registros[i]
                marcar registro sintético como modificado = true

    si diasEntre > 5:
        reportar gap (no se rellena)
```

**Complejidad temporal:** O(n × MAX\_DIAS\_GAP) ≈ O(n) ya que MAX\_DIAS\_GAP = 5 es constante  
**Complejidad espacial:** O(n + gaps) donde gaps ≤ n × 5 en el peor caso

**Justificación de forward-fill frente a interpolación lineal:** En finanzas, el precio de un activo en un día sin negociación es el último precio conocido, no un valor interpolado. Si una acción colombiana no se negoció el lunes por festivo, su "precio del lunes" es el precio del viernes anterior. La interpolación introduciría precios ficticios que distorsionarían los análisis de retornos.

**Impacto sobre análisis posteriores:** Los registros sintéticos tienen `volumen = 0`, lo cual los distingue de datos reales. Para los cálculos de retorno diario (R2, R3), estos registros producen retorno = 0%, que es la representación más fiel de un día sin negociación.

#### Algoritmo 4: Alineación de datasets — O(A × n)

Para que el dataset unificado sea coherente, todos los activos deben compartir el mismo rango temporal. Se calcula la **intersección** de los rangos de fechas:

```
inicioComun = máximo de todos los primeros registros
finComun    = mínimo de todos los últimos registros

Para cada activo:
    filtrar registros al rango [inicioComun, finComun]
```

**Complejidad:** O(A × n) donde A = número de activos, n = registros por activo  
**Complejidad espacial:** O(A × n) para el nuevo dataset

**Justificación de intersección vs unión:** La unión requeriría imputar datos para activos en fechas fuera de su rango disponible, introduciendo valores completamente artificiales. La intersección garantiza que todos los análisis comparativos (correlaciones, similitudes) usen solo observaciones donde todos los activos tienen datos reales.

### 3.6 Estructura de archivos generados

```
data/
├── EC.csv
├── CIB.csv
├── AVAL.csv
├── ... (un CSV por activo)
└── unified_dataset.csv     ← todos los activos, período alineado
```

**Esquema de cada CSV:**
```
simbolo,fecha,open,high,low,close,adjClose,volumen,modificado
EC,2021-05-06,9.07,9.49,9.01,9.32,9.32,5432100,false
```

El campo `modificado` permite al usuario identificar qué registros fueron alterados durante la limpieza (outliers detectados o días rellenados por forward-fill).

---

## 4. Requerimiento 2 — Similitud de series de tiempo

### 4.1 Descripción general

Se implementaron cuatro algoritmos de similitud entre series de tiempo financieras. Cada algoritmo captura un aspecto diferente de la relación entre dos activos, lo que permite un análisis comparativo más completo que usar una sola métrica.

**Preparación de los datos para el cálculo:**

Todos los algoritmos trabajan sobre los mismos datos base, preparados por `SimilarityService`:

1. **Alineación por fecha:** se construye un `TreeMap<LocalDate, Double>` para cada activo y se calcula la intersección de fechas comunes. Esto garantiza que los dos vectores tengan exactamente la misma longitud y que cada posición `i` corresponda al mismo día calendario.

2. **Cálculo de retornos diarios** (para Pearson, DTW y Coseno):

$$r_t = \frac{Close_t - Close_{t-1}}{Close_{t-1}}$$

3. **Euclidiana** trabaja directamente sobre los precios de cierre (con normalización Z-score interna).

---

### 4.2 Algoritmo 1 — Distancia Euclidiana

**Fórmula:**

$$d(X, Y) = \sqrt{\sum_{i=1}^{n} (z_{xi} - z_{yi})^2}$$

Donde $z_{xi} = \frac{x_i - \bar{x}}{\sigma_x}$ es la normalización Z-score del precio de cierre del activo X en el día $i$.

**Similitud derivada** (convierte distancia a escala [0, 1]):

$$similitud(X, Y) = \frac{1}{1 + d(X, Y)}$$

**Por qué Z-score antes de calcular la distancia:**  
Sin normalización, activos con precios en escalas diferentes (ej: EC ≈ $10 vs SPY ≈ $590) siempre aparecerían como "muy distintos" aunque sus trayectorias fueran idénticas en forma. El Z-score estandariza ambas series a media 0 y desviación 1, haciendo la comparación de formas independiente de la escala absoluta de precios.

**Interpretación:**  
La Euclidiana mide diferencias punto a punto en la misma posición temporal. Si dos series tienen el mismo patrón pero uno va "adelantado" unos días respecto al otro, la distancia será grande aunque las formas sean similares. Para capturar esos desfases existe DTW.

**Pseudocódigo:**
```
normalizar X con Z-score → xNorm
normalizar Y con Z-score → yNorm
suma = 0
Para i = 0 hasta n-1:
    diff = xNorm[i] - yNorm[i]
    suma += diff²
retornar √suma
```

**Complejidad temporal:** O(n) — dos pasadas para Z-score + una pasada para la suma  
**Complejidad espacial:** O(n) — arreglos normalizados temporales

---

### 4.3 Algoritmo 2 — Correlación de Pearson

**Fórmula:**

$$r(X, Y) = \frac{\sum_{i=1}^{n}(r_{xi} - \bar{r}_x)(r_{yi} - \bar{r}_y)}{\sqrt{\sum_{i=1}^{n}(r_{xi} - \bar{r}_x)^2} \cdot \sqrt{\sum_{i=1}^{n}(r_{yi} - \bar{r}_y)^2}}$$

Donde $r_{xi}$ y $r_{yi}$ son los retornos diarios del activo X e Y respectivamente.

**Rango:** $[-1, 1]$  
**Por qué sobre retornos y no sobre precios:**  
Los precios de activos financieros son series no estacionarias (tienen tendencia). La correlación de Pearson sobre precios en tendencia puede dar valores artificialmente altos aunque los activos no estén realmente relacionados. Los retornos diarios son (aproximadamente) estacionarios y reflejan mejor la relación real entre movimientos.

**Interpretación financiera:**  
$r \approx +1$: los activos se mueven juntos (ej: VOO y SPY que replican el mismo índice)  
$r \approx 0$: movimientos independientes (activos de mercados distintos)  
$r \approx -1$: movimientos opuestos (activos de cobertura)

**Pseudocódigo:**
```
mediaX = suma(retornosX) / n
mediaY = suma(retornosY) / n
covarianza = 0, varX = 0, varY = 0
Para i = 0 hasta n-1:
    dx = retornosX[i] - mediaX
    dy = retornosY[i] - mediaY
    covarianza += dx * dy
    varX += dx²
    varY += dy²
retornar covarianza / √(varX * varY)
```

**Complejidad temporal:** O(n) — dos pasadas (medias + covarianza/varianzas)  
**Complejidad espacial:** O(1) — solo variables acumuladoras

---

### 4.4 Algoritmo 3 — Dynamic Time Warping (DTW)

**Motivación:**  
La Euclidiana compara posición `i` de X con posición `i` de Y. Si dos activos tienen el mismo patrón de recuperación pero uno reacciona dos días antes que el otro, la Euclidiana los verá como muy distintos. DTW encuentra el **alineamiento óptimo** entre las dos secuencias, permitiendo que un punto de X se corresponda con varios puntos de Y (y viceversa).

**Algoritmo (Programación Dinámica):**

Sea $C[i][j] = |r_{xi} - r_{yj}|$ el costo local de alinear el día $i$ de X con el día $j$ de Y.

La matriz de costos acumulados $DTW[i][j]$ se construye como:

$$DTW[i][j] = C[i][j] + \min \begin{cases} DTW[i-1][j] & \text{inserción} \\ DTW[i][j-1] & \text{eliminación} \\ DTW[i-1][j-1] & \text{coincidencia diagonal} \end{cases}$$

La distancia DTW entre X e Y es $DTW[n-1][m-1]$ (esquina inferior derecha de la matriz).

**Optimización: Banda de Sakoe-Chiba**  
El DTW estándar es $O(n^2)$ en tiempo y espacio. La banda de Sakoe-Chiba restringe el cálculo a las celdas donde $|i - j| \leq w$, eliminando los alineamientos con desfase muy grande (que no son financieramente relevantes).

Con $w = 10\%$ de $n$:

| Versión | Complejidad temporal | Complejidad espacial | Operaciones (n=1260) |
|---------|---------------------|---------------------|----------------------|
| Sin banda | $O(n^2)$ | $O(n^2)$ | ~1.6M por par |
| Con banda $w=126$ | $O(n \cdot w)$ | $O(n \cdot w)$ | ~159K por par (~10× más rápido) |

Para los 231 pares del portafolio: sin banda ~370M ops, con banda ~37M ops.

**Pseudocódigo con banda:**
```
Para i = 0 hasta n-1:
    jIni = max(0, i - w)
    jFin = min(n-1, i + w)
    Para j = jIni hasta jFin:
        costo = |retornosX[i] - retornosY[j]|
        si i==0 y j==0:  DTW[i][j] = costo
        si i==0:         DTW[i][j] = costo + DTW[i][j-1]
        si j==0:         DTW[i][j] = costo + DTW[i-1][j]
        si no:           DTW[i][j] = costo + min(DTW[i-1][j], DTW[i][j-1], DTW[i-1][j-1])
retornar DTW[n-1][n-1] / n   ← normalizado por longitud
```

**Complejidad temporal:** $O(n \cdot w)$  
**Complejidad espacial:** $O(n \cdot w)$ — matriz recortada a la banda

---

### 4.5 Algoritmo 4 — Similitud por Coseno

**Fórmula:**

$$\cos(\theta) = \frac{X \cdot Y}{\|X\| \cdot \|Y\|} = \frac{\sum_{i=1}^{n} r_{xi} \cdot r_{yi}}{\sqrt{\sum_{i=1}^{n} r_{xi}^2} \cdot \sqrt{\sum_{i=1}^{n} r_{yi}^2}}$$

**Rango:** $[-1, 1]$

**Interpretación geométrica:**  
Los retornos diarios de un activo forman un vector en un espacio de $n$ dimensiones. La similitud por coseno mide el **ángulo** entre esos dos vectores, independientemente de su magnitud.  
$\cos(\theta) = +1$: mismo "rumbo" de retornos  
$\cos(\theta) = 0$: vectores ortogonales (sin relación)  
$\cos(\theta) = -1$: retornos opuestos

**Diferencia con Pearson:**  
Pearson resta la media (covarianza de desviaciones). El coseno usa valores crudos. Para retornos financieros con media ≈ 0, ambas métricas suelen dar resultados similares. La diferencia aparece cuando un activo tiene un retorno medio sistemáticamente positivo o negativo: el coseno lo captura, Pearson lo neutraliza.

**Pseudocódigo:**
```
productoPunto = 0, normaX = 0, normaY = 0
Para i = 0 hasta n-1:   ← una sola pasada
    productoPunto += retornosX[i] * retornosY[i]
    normaX        += retornosX[i]²
    normaY        += retornosY[i]²
retornar productoPunto / (√normaX × √normaY)
```

**Complejidad temporal:** O(n) — **una sola pasada** (más eficiente que Pearson)  
**Complejidad espacial:** O(1)

---

### 4.6 Comparación de los cuatro algoritmos

| Algoritmo | Entrada | Rango | Maneja desfase | Complejidad |
|-----------|---------|-------|----------------|-------------|
| Euclidiana | Precios (Z-score) | (0, 1] | No | O(n) |
| Pearson | Retornos | [-1, 1] | No | O(n) |
| DTW | Retornos | [0, ∞) | **Sí** | O(n·w) |
| Coseno | Retornos | [-1, 1] | No | O(n) |

---

### 4.7 Resultados del portafolio

**ETL:** 22 activos, 1.304 registros por activo (2021-05-06 → 2026-05-05), 28.688 registros totales.  
**Similitud:** C(22,2) = 231 pares calculados.

**Top 5 pares más similares (Pearson):**

| Par | Euclidiana | Pearson | DTW | Coseno |
|-----|-----------|---------|-----|--------|
| VOO vs IVV | 0.8289 | +0.9981 | 0.0003 | +0.9981 |
| SPY vs IVV | 0.8463 | +0.9976 | 0.0003 | +0.9976 |
| VOO vs SPY | 0.8467 | +0.9974 | 0.0003 | +0.9974 |
| VOO vs VTI | 0.3137 | +0.9943 | 0.0008 | +0.9943 |
| IVV vs VTI | 0.3080 | +0.9939 | 0.0009 | +0.9939 |

*Interpretación:* VOO, SPY e IVV replican el mismo índice (S&P 500), por lo que su correlación es prácticamente perfecta. La diferencia en Euclidiana (0.83 vs 0.31 para VTI) se explica porque VTI tiene un precio ligeramente diferente incluso después del Z-score.

**Bottom 5 pares menos similares (Pearson):**

| Par | Euclidiana | Pearson | DTW | Coseno |
|-----|-----------|---------|-----|--------|
| GLD vs XLF | 0.0500 | +0.0304 | 0.0067 | +0.0322 |
| AVAL vs TLT | 0.0385 | +0.0017 | 0.0117 | +0.0016 |
| TLT vs XLF | 0.0160 | -0.0257 | 0.0063 | -0.0266 |
| EC vs TLT | 0.0304 | -0.0522 | 0.0126 | -0.0527 |
| TLT vs XLE | 0.0141 | **-0.1225** | 0.0084 | -0.1239 |

*Interpretación:* TLT (bonos del tesoro 20+ años) tiene correlación negativa con activos del sector financiero (XLF) y energía (XLE). Esto es consistente con el fenómeno conocido como "flight to safety": cuando los mercados de renta variable caen, los inversores refugian capital en bonos, haciendo que el precio de TLT suba cuando XLF y XLE bajan.

**Correlación promedio del portafolio:** +0.4389  
Un valor positivo moderado indica que el portafolio tiene diversificación razonable pero comparte exposición al ciclo económico general (mercado alcista o bajista afecta a la mayoría de activos en la misma dirección).

**Archivos generados:**
- `data/similarity_results.csv` — 231 filas con los 4 métricas por par
- `data/pearson_matrix.csv` — matriz 22×22 lista para el heatmap (R4)

---

## 5. Requerimiento 3 — Patrones y volatilidad
*(Se completará al finalizar la implementación)*

---

## 6. Requerimiento 4 — Dashboard visual
*(Se completará al finalizar la implementación)*

---

## 7. Requerimiento 5 — Despliegue
*(Se completará al finalizar la implementación)*

---

## 8. Sección IA — Uso de Inteligencia Artificial Generativa

### Declaración de uso

Durante el desarrollo de este proyecto se utilizó **Claude (Anthropic)** como herramienta de soporte en el diseño, implementación y documentación. El uso se limitó a:
- Apoyo en decisiones de arquitectura y selección de herramientas
- Revisión y corrección de código Java
- Explicación de conceptos matemáticos y algorítmicos
- Generación de la documentación técnica que aquí se presenta

El diseño algorítmico, la comprensión de las métricas utilizadas y el análisis de complejidad fueron desarrollados y verificados por los estudiantes. A continuación se presentan las preguntas clave planteadas a la IA y sus respuestas, que ilustran el razonamiento detrás de las decisiones técnicas del proyecto.

---

### P1: ¿Por qué Java y no Python para este proyecto?

**Respuesta:**

Python es el lenguaje dominante en ciencia de datos y análisis financiero, gracias a librerías como pandas, NumPy y matplotlib. Sin embargo, para este proyecto Java presenta ventajas importantes:

1. **Transparencia algorítmica:** El proyecto exige implementar los algoritmos de forma explícita, sin funciones de alto nivel. En Java, la ausencia de librerías científicas "obliga" a implementar todo desde cero (distancia euclidiana, DTW, Pearson), haciendo el comportamiento algorítmico completamente visible. En Python la tentación de usar `scipy.spatial.distance` o `statsmodels` sería difícil de resistir.

2. **Estructura tipada:** Java es un lenguaje fuertemente tipado, lo que facilita modelar estructuras financieras con seguridad (`PriceRecord` con campos explícitos) y detectar errores en tiempo de compilación en lugar de ejecución.

3. **Preparación para el mundo laboral:** En sistemas empresariales y aplicaciones financieras de producción, Java y el ecosistema Spring son ampliamente usados. El proyecto resulta también un ejercicio de aplicación del lenguaje en contexto real.

4. **HttpClient nativo:** Java 11+ incluye `java.net.http.HttpClient`, suficientemente potente para las peticiones HTTP del ETL sin dependencias externas, cumpliendo el requisito de implementar la descarga manualmente.

**Contrapartida:** El análisis exploratorio y las visualizaciones son más verbosas en Java que en Python. Para el dashboard (R4) se optó por delegar las gráficas al frontend (HTML + Chart.js), donde JavaScript tiene ventajas claras sobre Java Swing o JavaFX.

---

### P2: ¿Por qué Twelve Data y no Yahoo Finance, Alpha Vantage u otras fuentes?

**Respuesta:**

Durante el desarrollo se evaluaron tres fuentes de datos:

| API | Límite gratuito | Autenticación | Resultado |
|-----|----------------|---------------|-----------|
| Yahoo Finance | Sin límite formal | Cookie + Crumb | **Falló:** la página de consentimiento de privacidad (GDPR/LATAM) bloquea la sesión desde Colombia antes de que se establezcan las cookies de autenticación |
| Alpha Vantage | 25 req/día | API Key | **Insuficiente:** con 22 activos se agota el límite en una sola ejecución. Si el proceso falla a mitad, no se puede reintentar el mismo día |
| **Twelve Data** | 800 req/día | API Key | **Funciona:** 22 activos usan solo el 2.75% del límite diario. El proceso puede ejecutarse ~36 veces al día sin restricciones |

**Por qué falló Yahoo Finance técnicamente:** Yahoo Finance muestra una página de consentimiento de privacidad (`consent.yahoo.com`) en países de América Latina antes de establecer las cookies de sesión. El mecanismo cookie+crumb que Yahoo Finance usa para autenticar las descargas de datos no se puede completar porque la cookie de sesión nunca se establece correctamente cuando la petición proviene de una IP colombiana.

**Por qué se descartó Stooq:** Stooq.com tiene protección anti-bot (Cloudflare) que devuelve páginas HTML en lugar de CSV cuando detecta peticiones programáticas, incluso con cabeceras de navegador realistas.

**Ventajas adicionales de Twelve Data para este proyecto:**
- Devuelve CSV directamente (sin necesidad de librería JSON)
- Soporta todos los activos del portafolio (NYSE ADRs + ETFs)
- La respuesta incluye exactamente el rango de fechas solicitado
- Documentación clara y respuestas de error descriptivas

---

### P3: ¿Por qué Spring Boot y no Java puro con un `main` simple?

**Respuesta:**

Spring Boot aporta tres beneficios concretos para este proyecto:

1. **Inyección de dependencias (DI):** Permite que `ETLPipeline` reciba automáticamente las instancias de `DataFetcher`, `DataParser` y `DataCleaner` sin construirlas manualmente. Esto facilita el testing y la separación de responsabilidades.

2. **Configuración externalizada:** El API key de Twelve Data se configura en `application.properties` con `@Value`, sin necesidad de hardcodearlo en el código ni pasarlo como argumento de línea de comandos.

3. **Preparación para R5 (aplicación web):** El requerimiento 5 exige desplegar el sistema como aplicación web. Con Spring Boot, agregar el servidor web es tan simple como cambiar `spring-boot-starter` por `spring-boot-starter-web` en el `pom.xml`. Si el proyecto hubiera comenzado con Java puro, habría que reescribir la estructura completa.

**Costo de Spring Boot:** Añade ~15 MB al artefacto final y ~1-2 segundos al tiempo de arranque. Para un proyecto académico esto es insignificante.

---

### P4: ¿Por qué usar forward-fill para datos faltantes y no interpolación lineal o eliminación?

**Respuesta:**

Hay tres estrategias comunes para manejar datos faltantes en series financieras:

| Estrategia | Descripción | Problema |
|-----------|-------------|---------|
| **Eliminación** | Descartar fechas sin datos | Pierde coherencia temporal; el análisis no puede asumir periodicidad diaria |
| **Interpolación lineal** | Precio estimado = promedio entre anterior y siguiente | Introduce precios que **nunca existieron**; distorsiona los retornos diarios |
| **Forward-fill** | Propagar el último precio conocido | Representa fielmente la realidad: si no hubo negociación, el precio "vigente" es el último conocido |

**Justificación financiera:** En los mercados, el precio de un activo en un día sin negociación es el precio del cierre anterior. Los operadores y sistemas de riesgo utilizan este precio para valorar portafolios. No tiene sentido económico decir que un activo valió "el promedio entre el viernes y el martes" durante el fin de semana o un festivo.

**Impacto en el análisis:** Los días rellenados con forward-fill producen `retorno = 0%` (precio no cambió), lo cual es la representación más honesta de un día sin movimiento. Si se usara interpolación lineal, esos días "fabricarían" retornos positivos o negativos que no ocurrieron, contaminando los cálculos de volatilidad (R3) y las métricas de similitud (R2).

---

### P5: ¿Por qué alinear los datasets por intersección de fechas y no por unión?

**Respuesta:**

**Intersección:** solo incluir fechas donde TODOS los activos tienen datos.  
**Unión:** incluir todas las fechas, rellenando huecos para activos que no tienen datos en esa fecha.

La alineación por **intersección** se eligió por estas razones:

1. **Comparabilidad garantizada:** Los algoritmos de similitud (R2) calculan distancias entre vectores de igual longitud. Con la intersección, todos los vectores tienen exactamente las mismas fechas y la misma longitud, sin necesidad de lógica adicional de alineación en cada algoritmo.

2. **Sin imputación masiva:** La unión requeriría inventar precios para activos colombianos en fechas que son festivos locales pero hábiles en NYSE. Esto introduciría volúmenes de datos artificiales significativos.

3. **Pérdida mínima de datos:** Los principales mercados NYSE, NASDAQ y BVC comparten la mayoría de sus días hábiles. La intersección típicamente cubre más del 95% del período analizado.

**Cuándo la unión sería preferible:** Si el análisis requiriera series completas de cada activo de forma independiente (por ejemplo, calcular la volatilidad individual sin comparar activos), la unión sería más apropiada. Para los algoritmos de similitud comparativa, la intersección es la opción correcta.

---

### P6: ¿Qué es el mecanismo cookie+crumb de Yahoo Finance y por qué falló?

**Respuesta:**

Yahoo Finance implementa un mecanismo de autenticación de dos pasos para proteger su API de descargas masivas automatizadas:

1. **Cookie de sesión:** Al visitar `finance.yahoo.com`, el servidor establece una cookie de sesión en el navegador (identificador único de la visita).

2. **Crumb:** Usando esa cookie, se hace una segunda petición a `/v1/test/getcrumb` que devuelve un token corto (el "crumb", ~12 caracteres). Este token está **vinculado** a la cookie: solo funciona si se envía junto con la cookie que lo generó.

3. **Descarga:** Cada petición de datos históricos debe incluir tanto la cookie como el crumb.

**Por qué falló:** Yahoo Finance redirige a una página de consentimiento de privacidad (`consent.yahoo.com`) antes de establecer la cookie de sesión. Esta redirección ocurre para usuarios en ciertas regiones. Como la cookie nunca se establece correctamente, el crumb tampoco se genera, y todas las peticiones de descarga devuelven HTTP 401 (No autorizado).

Este tipo de problema es característico de las APIs no oficiales: funcionan de forma no documentada y pueden cambiar su comportamiento en cualquier momento, lo que las hace poco confiables para proyectos que requieren reproducibilidad.

---

### P7: ¿Cuál es la complejidad total del proceso ETL y qué la determina?

**Respuesta:**

Sea:
- A = número de activos (22 en este proyecto)
- n = número de registros por activo (~1260 días hábiles en 5 años)
- N = A × n = total de registros

| Paso | Complejidad | Factor dominante |
|------|-------------|-----------------|
| Descarga (DataFetcher) | O(A) | Una petición HTTP por activo |
| Parsing (DataParser) | O(N) | Una pasada por cada línea |
| Deduplicación | O(N) | Inserción en HashMap |
| Outlier detection | O(N) | Una pasada por cada registro |
| Forward-fill | O(N) | Una pasada + gaps pequeños |
| Alineación | O(A × n) = O(N) | Filtrado por fecha |
| **Total** | **O(N)** | Proceso lineal en registros |

La complejidad algorítmica es **O(N)** — lineal en el número total de registros. El factor dominante en tiempo de reloj real no es la complejidad algorítmica sino la **latencia de red** (A peticiones HTTP), que es independiente del tamaño de los datos. Con 22 activos y 8 s de pausa entre peticiones, el tiempo de red ≈ 3 minutos, mientras que el procesamiento local de ~27,000 registros toma milisegundos.

---

---

### P8: ¿Por qué DTW es más apropiado que la distancia euclidiana para comparar series financieras?

**Respuesta:**

La distancia Euclidiana compara el punto $i$ de X con el punto $i$ de Y. Si dos activos tienen exactamente el mismo patrón de movimiento pero uno reacciona con 2 días de retraso al mismo evento macroeconómico, la Euclidiana los verá como muy distintos aunque su comportamiento sea fundamentalmente el mismo.

DTW resuelve esto buscando el alineamiento óptimo: permite que un punto de X se corresponda con múltiples puntos de Y. El algoritmo construye una matriz de costos acumulados y encuentra el camino de mínimo costo desde $(0,0)$ hasta $(n-1, n-1)$, usando programación dinámica.

**Ejemplo concreto:** Si el sector energético colombiano (EC) reacciona a una caída del petróleo 3 días después que el sector energético de EE.UU. (XLE), la Euclidiana diría que son poco similares. DTW encuentra el alineamiento que compensa ese desfase y daría una distancia mucho menor, revelando la relación real entre ambos activos.

**Cuándo preferir Euclidiana:** Cuando la sincronización temporal es exactamente lo que se quiere medir, o cuando las series son muy largas y el costo computacional de DTW ($O(n^2)$) es prohibitivo.

**Cuándo preferir DTW:** Cuando se buscan patrones similares que pueden ocurrir con desfase, como ciclos económicos entre mercados emergentes y desarrollados.

---

### P9: ¿Qué significa matemáticamente la similitud por coseno aplicada a vectores de retornos diarios?

**Respuesta:**

Cada activo genera una secuencia de $n$ retornos diarios. Esa secuencia puede interpretarse como un **vector en $\mathbb{R}^n$**: cada día es una dimensión, y el valor en esa dimensión es el retorno de ese día.

La similitud por coseno mide el **ángulo $\theta$** entre dos vectores en ese espacio de $n$ dimensiones:

$$\cos(\theta) = \frac{\vec{X} \cdot \vec{Y}}{|\vec{X}| \cdot |\vec{Y}|}$$

Lo crucial es que **ignora la magnitud** (longitud de los vectores) y solo mide la **dirección**. Dos activos con retornos promedio del 0.1% diario y del 2% diario tendrán similitud por coseno alta si sus retornos se mueven en la misma dirección relativa, aunque uno "se mueva más" que el otro.

**Diferencia con Pearson:** Pearson resta la media antes de calcular, lo que neutraliza cualquier sesgo positivo o negativo sistemático. El coseno usa los valores crudos: si un activo sube consistentemente (media alta) y el otro es más volátil alrededor de cero, el coseno captura esa diferencia de "rumbo" general. En la práctica, para retornos financieros donde la media es pequeña (típicamente < 0.1% diario), ambas métricas producen resultados muy similares, como se observó en los resultados del portafolio.

---

### P10: ¿Cuál es la complejidad de DTW y cómo se optimiza con la banda de Sakoe-Chiba?

**Respuesta:**

**DTW estándar:** construye una matriz de $n \times m$ (donde $n$ y $m$ son las longitudes de las dos series). Para cada celda $(i,j)$, calcula el mínimo de tres predecesores. Costo total: $O(n \cdot m)$ tiempo y espacio. Para series de igual longitud: $O(n^2)$.

Con 1.260 días hábiles por activo: $1260^2 \approx 1{,}6 \text{ millones}$ de operaciones por par. Para 231 pares: $\approx 370$ millones de operaciones.

**Optimización Sakoe-Chiba:** restringe el cálculo a las celdas donde $|i - j| \leq w$ (banda diagonal de ancho $w$). Las celdas fuera de la banda se inicializan con $+\infty$ y nunca se calculan.

Costo con banda: $O(n \cdot w)$ tiempo y espacio.

**Selección del ancho $w$:** en este proyecto se usó $w = 10\% \cdot n = 126$ días. Esto permite detectar alineamientos con desfase de hasta 126 días hábiles (~6 meses), que es un horizonte razonable para correlaciones entre mercados internacionales. Un $w$ mayor captura más desfases pero aumenta el costo computacional.

| $w$ | Interpretación | Costo por par | 231 pares |
|-----|---------------|---------------|-----------|
| 0 | Solo alineamiento diagonal (= Euclidiana) | $O(n)$ | Rápido |
| 126 (10%) | Desfase de hasta 6 meses | $O(n \cdot 126)$ | ~37M ops |
| 1260 (100%) | Sin restricción (DTW completo) | $O(n^2)$ | ~370M ops |

---

### P11: ¿Por qué ocurre el bug del separador decimal y cómo se corrigió?

**Respuesta:**

Java hereda la configuración regional del sistema operativo. En Windows con configuración en español de Colombia, el separador decimal es la coma (`,`), no el punto. Esto afecta a `String.format("%.4f", 591.93)` que produce `"591,9300"` en lugar de `"591.9300"`.

El problema se manifiesta al guardar los CSV de precios: una línea como:
```
VOO,2025-05-05,591.9300,...
```
se guarda como:
```
VOO,2025-05-05,591,9300,...
```
Al leer el archivo y dividir por coma, el número `591.93` queda fragmentado en `"591"` y `"9300"`, haciendo que todos los precios cargados sean incorrectos. El resultado visible fue una correlación VOO-SPY de -0.01 (debería ser +0.997).

**Corrección:** pasar `Locale.US` explícitamente en todos los `String.format` que escriben decimales a archivos:
```java
String.format(Locale.US, "%.4f", valor);  // siempre usa punto decimal
```

Este es un bug clásico de internacionalización en proyectos Java que mezclan código con salida en archivos destinados a ser parseados programáticamente.

---

### Preguntas adicionales sobre requerimientos futuros
*(Se irán completando conforme avancemos)*

- **P12:** ¿Qué es la volatilidad histórica anualizada y cómo se relaciona con la desviación estándar? *(R3)*
- **P13:** ¿Por qué una ventana deslizante es más apropiada que un análisis global para detectar patrones en series financieras? *(R3)*
- **P14:** ¿Qué criterios determinan si un activo es "conservador", "moderado" o "agresivo"? *(R3)*
