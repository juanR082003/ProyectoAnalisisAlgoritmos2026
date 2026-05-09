# Proyecto Final — Análisis de Algoritmos 2026-1
**Universidad del Quindío — Ingeniería de Sistemas y Computación**

Análisis algorítmico de series de tiempo financieras sobre un portafolio de 22 activos (acciones colombianas como ADRs + ETFs globales).

---

## Tecnologías

- Java 17 + Spring Boot 3.2
- Apache Maven
- API: Twelve Data (datos históricos OHLCV)

## Requerimientos implementados

| # | Descripción | Estado |
|---|-------------|--------|
| R1 | ETL: extracción, limpieza y unificación de datos | ✅ |
| R2 | Algoritmos de similitud (Euclidiana, Pearson, DTW, Coseno) | ✅ |
| R3 | Ventana deslizante + volatilidad + clasificación de riesgo | ✅ |
| R4 | Dashboard visual (heatmap, candlestick) | 🔄 |
| R5 | Despliegue como aplicación web | 🔄 |

## Cómo ejecutar

### 1. Obtener API key gratuita
Regístrate en [twelvedata.com](https://twelvedata.com/pricing) (plan Free) y copia tu API key.

### 2. Configurar la clave
```bash
cp src/main/resources/application.properties.example src/main/resources/application.properties
# Edita application.properties y reemplaza YOUR_FREE_API_KEY_HERE con tu clave
```

### 3. Ejecutar
```bash
# Con Maven instalado:
mvn spring-boot:run

# Sin Maven (descarga automático):
.\run.ps1        # Windows PowerShell
```

El primer arranque descarga ~3 minutos los datos de los 22 activos.
Las ejecuciones siguientes cargan desde caché local (`data/`) instantáneamente.

## Portafolio analizado (22 activos)

| Categoría | Símbolos |
|-----------|----------|
| Colombianas (ADR NYSE) | EC, CIB, AVAL |
| ETFs Latinoamérica | ILF, EWZ, ARGT |
| Índices amplios | VOO, SPY, QQQ, IVV, VTI, DIA, IEMG |
| Renta fija / materias primas | GLD, TLT, EMB |
| Sectoriales | XLF, XLE, XLK, XLV, XLY, XLU |

## Archivos generados (en `data/`, no versionados)

| Archivo | Descripción |
|---------|-------------|
| `data/{SIMBOLO}.csv` | Histórico limpio por activo |
| `data/unified_dataset.csv` | Dataset unificado (28,688 registros) |
| `data/similarity_results.csv` | 231 pares con 4 métricas de similitud |
| `data/pearson_matrix.csv` | Matriz de correlación 22×22 |
| `data/pattern_results.csv` | Frecuencia de patrones por activo |
| `data/volatility_results.csv` | Volatilidad y categoría de riesgo |
