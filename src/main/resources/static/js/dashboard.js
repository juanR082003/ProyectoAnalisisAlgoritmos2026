'use strict';

// ── Estado global ─────────────────────────────────────────────────────────────
let candlestickChart = null;
let volatilityChart  = null;
let candlestickData  = null;  // caché de datos del activo actual

// ── Arranque ──────────────────────────────────────────────────────────────────
(async function init() {
    await waitForReady();
    document.getElementById('loading-screen').style.display = 'none';
    document.getElementById('app').style.display = 'block';

    await loadResumen();
    await poblarTodosLosSelectores();
})();

/** Espera hasta que el backend haya terminado de cargar todos los datos. */
async function waitForReady() {
    while (true) {
        try {
            const status = await fetchJSON('/api/status');
            if (status.ready) return;
        } catch (e) { /* servidor arrancando */ }
        await sleep(2500);
    }
}

// ── Navegación entre tabs ─────────────────────────────────────────────────────
function showTab(nombre) {
    document.querySelectorAll('.tab-content-panel').forEach(p => p.style.display = 'none');
    document.querySelectorAll('#mainTabs .nav-link').forEach(a => a.classList.remove('active'));
    document.getElementById('tab-' + nombre).style.display = 'block';
    document.querySelector(`[onclick="showTab('${nombre}')"]`).classList.add('active');

    if (nombre === 'heatmap')  loadHeatmap();
    if (nombre === 'velas')    loadCandlestick();
    if (nombre === 'riesgo')   loadRiesgo();
    if (nombre === 'patrones') loadPatrones();
}

// ── TAB: Resumen ──────────────────────────────────────────────────────────────
async function loadResumen() {
    const [similarity, patterns, assets] = await Promise.all([
        fetchJSON('/api/similarity'),
        fetchJSON('/api/patterns'),
        fetchJSON('/api/assets'),
    ]);

    // Estadísticas globales
    const totalRecords = patterns.reduce((s, p) => s + p.nDias, 0);
    document.getElementById('stat-activos').textContent   = assets.length;
    document.getElementById('stat-registros').textContent = totalRecords.toLocaleString();
    document.getElementById('stat-pares').textContent     = similarity.length;
    document.getElementById('stat-periodo').textContent   = '5 años';
    document.getElementById('nav-info').textContent       =
        `${assets.length} activos · ${totalRecords.toLocaleString()} registros`;

    // Top/Bottom 5 por Pearson
    const sorted = [...similarity].sort((a, b) => b.pearson - a.pearson);
    renderPairTable('tabla-top',    sorted.slice(0, 5));
    renderPairTable('tabla-bottom', sorted.slice(-5).reverse());

}

function renderPairTable(id, pares) {
    const t = document.getElementById(id);
    t.innerHTML = `<thead><tr><th>Par</th><th>Pearson</th><th>DTW</th><th>Coseno</th></tr></thead>`;
    const tbody = t.createTBody();
    pares.forEach(p => {
        const tr = tbody.insertRow();
        tr.innerHTML = `
            <td><strong>${p.simboloA}</strong> vs <strong>${p.simboloB}</strong></td>
            <td>${formatNum(p.pearson, true)}</td>
            <td>${p.dtwDistancia.toFixed(4)}</td>
            <td>${formatNum(p.coseno, true)}</td>`;
    });
}

// ── TAB: Patrones ─────────────────────────────────────────────────────────────

let patronesChart = null;

/** Carga (o recarga) los patrones con la ventana seleccionada en el selector. */
async function loadPatrones() {
    const ventana = document.getElementById('select-ventana')?.value || 3;
    const data    = await fetchJSON(`/api/patterns?ventana=${ventana}`);

    document.getElementById('patrones-titulo').textContent =
        `Frecuencia de patrones — ventana = ${ventana} día${ventana > 1 ? 's' : ''}`;

    // Ordenar por P1 descendente para que el gráfico sea más legible
    data.sort((a, b) => b.freqRelP1 - a.freqRelP1);

    const labels = data.map(d => d.simbolo);

    const ctx = document.getElementById('chart-patrones').getContext('2d');
    if (patronesChart) patronesChart.destroy();

    patronesChart = new Chart(ctx, {
        type: 'bar',
        data: {
            labels,
            datasets: [
                {
                    label: `P1 Racha alcista ≥${ventana}d consecutivos (%)`,
                    data: data.map(d => d.freqRelP1),
                    backgroundColor: 'rgba(25, 135, 84, 0.75)',
                    borderRadius: 3,
                },
                {
                    label: `P2 Cluster volátil ≥${ventana}d con |ret|>1.5% (%)`,
                    data: data.map(d => d.freqRelP2),
                    backgroundColor: 'rgba(220, 53, 69, 0.75)',
                    borderRadius: 3,
                }
            ]
        },
        options: {
            responsive: true, maintainAspectRatio: false,
            plugins: {
                legend: { display: true, position: 'top' },
                tooltip: {
                    callbacks: {
                        label: ctx => ` ${ctx.dataset.label.split('(')[0].trim()}: ${ctx.raw.toFixed(2)}%`
                    }
                }
            },
            scales: {
                x: { ticks: { maxRotation: 45 } },
                y: {
                    title: { display: true, text: 'Frecuencia relativa (%)' },
                    beginAtZero: true
                }
            }
        }
    });

    // Tabla detallada
    const tabla = document.getElementById('tabla-patrones-tab');
    tabla.innerHTML = `<thead><tr>
        <th>Símbolo</th>
        <th>Días</th>
        <th>P1 — Racha alcista</th><th>P1 (%)</th>
        <th>P2 — Cluster volátil</th><th>P2 (%)</th>
    </tr></thead>`;
    const tbody = tabla.createTBody();
    data.forEach(p => {
        const tr = tbody.insertRow();
        tr.innerHTML = `
            <td><strong>${p.simbolo}</strong></td>
            <td class="text-muted">${p.nDias}</td>
            <td>${p.frecuenciaP1}</td>
            <td>${p.freqRelP1.toFixed(2)}%</td>
            <td>${p.frecuenciaP2}</td>
            <td>${p.freqRelP2.toFixed(2)}%</td>`;
    });
}

// ── TAB: Mapa de Calor (Heatmap) ─────────────────────────────────────────────
async function loadHeatmap() {
    const container = document.getElementById('heatmap-container');
    if (container.children.length > 0) return; // ya renderizado

    const data = await fetchJSON('/api/pearson-matrix');
    const { symbols, matrix } = data;
    const n = symbols.length;

    const table = document.createElement('table');
    table.className = 'heatmap-table';

    // Fila de encabezado
    const thead = table.createTHead();
    const headerRow = thead.insertRow();
    headerRow.insertCell().className = 'row-header'; // esquina vacía
    symbols.forEach(s => {
        const th = document.createElement('th');
        th.textContent = s;
        headerRow.appendChild(th);
    });

    // Filas de datos
    const tbody = table.createTBody();
    for (let i = 0; i < n; i++) {
        const row = tbody.insertRow();
        // Encabezado de fila
        const rowHeader = row.insertCell();
        rowHeader.className = 'row-header';
        rowHeader.textContent = symbols[i];

        for (let j = 0; j < n; j++) {
            const cell = row.insertCell();
            const r    = matrix[i][j];
            cell.style.backgroundColor = correlationToColor(r);
            cell.style.color           = Math.abs(r) > 0.45 ? '#fff' : '#333';
            cell.textContent           = r.toFixed(2);
            cell.title                 = `${symbols[i]} vs ${symbols[j]}: ${r.toFixed(4)}`;
        }
    }

    container.appendChild(table);
}

/**
 * Interpola entre blanco (r=0) y azul (r=+1) o rojo (r=-1).
 * Color scheme estándar para matrices de correlación financieras.
 */
function correlationToColor(r) {
    const t = Math.max(-1, Math.min(1, r));
    if (t >= 0) {
        // blanco (255,255,255) → azul Bootstrap (13,110,253)
        return `rgb(${lerp(255,13,t)},${lerp(255,110,t)},${lerp(255,253,t)})`;
    } else {
        // blanco (255,255,255) → rojo Bootstrap (220,53,69)
        const u = -t;
        return `rgb(${lerp(255,220,u)},${lerp(255,53,u)},${lerp(255,69,u)})`;
    }
}
const lerp = (a, b, t) => Math.round(a + (b - a) * t);

// ── TAB: Gráfico de Velas ─────────────────────────────────────────────────────

/**
 * Llena los tres selectores de la aplicación con la lista de 22 activos.
 * Se hace una sola llamada a /api/assets para los tres a la vez.
 */
async function poblarTodosLosSelectores() {
    const assets = await fetchJSON('/api/assets');

    const selVelas = document.getElementById('select-symbol');
    const selA     = document.getElementById('sim-symbol-a');
    const selB     = document.getElementById('sim-symbol-b');

    assets.forEach(s => {
        selVelas.appendChild(new Option(s, s));
        selA.appendChild(new Option(s, s));
        selB.appendChild(new Option(s, s));
    });

    // Preseleccionar VOO / SPY como par de referencia en "Comparar Activos"
    selA.value = 'VOO';
    selB.value = 'SPY';
}

// Alias que mantiene compatibilidad con cualquier llamada a poblarSelectorActivos
const poblarSelectorActivos = poblarTodosLosSelectores;

async function loadCandlestick() {
    const symbol = document.getElementById('select-symbol').value;
    const days   = document.getElementById('select-days').value;
    if (!symbol) return;

    candlestickData = await fetchJSON(`/api/dataset/${symbol}?days=${days}`);
    renderCandlestick(candlestickData);
}

function renderCandlestick(data) {
    const { symbol, records, sma20, sma50 } = data;
    const ctx = document.getElementById('chart-candlestick').getContext('2d');

    if (candlestickChart) candlestickChart.destroy();

    // Dataset OHLC para el plugin financiero
    const ohlcData = records.map(r => ({
        x: new Date(r.date).getTime(),
        o: r.open, h: r.high, l: r.low, c: r.close
    }));

    // Datasets SMA (líneas superpuestas)
    const sma20Data = records.map((r, i) =>
        sma20[i] != null ? { x: new Date(r.date).getTime(), y: sma20[i] } : null
    ).filter(Boolean);

    const sma50Data = records.map((r, i) =>
        sma50[i] != null ? { x: new Date(r.date).getTime(), y: sma50[i] } : null
    ).filter(Boolean);

    const datasets = [{
        label: symbol + ' (OHLC)',
        type: 'candlestick',
        data: ohlcData,
        color: { up: '#198754', down: '#dc3545', unchanged: '#6c757d' },
    }];

    if (document.getElementById('chk-sma20').checked) {
        datasets.push({
            label: 'SMA-20', type: 'line',
            data: sma20Data, borderColor: '#0d6efd',
            borderWidth: 1.5, pointRadius: 0, spanGaps: true, tension: 0,
        });
    }
    if (document.getElementById('chk-sma50').checked) {
        datasets.push({
            label: 'SMA-50', type: 'line',
            data: sma50Data, borderColor: '#fd7e14',
            borderWidth: 1.5, pointRadius: 0, spanGaps: true, tension: 0,
        });
    }

    candlestickChart = new Chart(ctx, {
        type: 'candlestick',
        data: { datasets },
        options: {
            responsive: true, maintainAspectRatio: false,
            plugins: {
                title: { display: true, text: `${symbol} — Gráfico de Velas con Medias Móviles` },
                legend: { display: true },
            },
            scales: {
                x: {
                    type: 'time',
                    time: { unit: 'month', displayFormats: { month: 'MMM yyyy' } },
                    ticks: { maxRotation: 0 },
                },
                y: { title: { display: true, text: 'Precio (USD)' } },
            },
        }
    });
}

function updateSMA() {
    if (candlestickData) renderCandlestick(candlestickData);
}

// ── TAB: Análisis de Riesgo ───────────────────────────────────────────────────
async function loadRiesgo() {
    if (volatilityChart) return; // ya renderizado

    const data = await fetchJSON('/api/volatility');

    // Gráfico de barras horizontales
    const ctx = document.getElementById('chart-volatility').getContext('2d');
    const colores = data.map(d => {
        if (d.categoria === 'Conservador') return '#198754';
        if (d.categoria === 'Moderado')    return '#fd7e14';
        return '#dc3545';
    });

    volatilityChart = new Chart(ctx, {
        type: 'bar',
        data: {
            labels: data.map(d => d.simbolo),
            datasets: [{
                label: 'Volatilidad anualizada (%)',
                data: data.map(d => d.volAnualizada),
                backgroundColor: colores,
                borderRadius: 4,
            }]
        },
        options: {
            indexAxis: 'y',
            responsive: true, maintainAspectRatio: false,
            plugins: {
                legend: { display: false },
                title: { display: true, text: 'Volatilidad Histórica Anualizada — σ_a = σ_diaria × √252' },
                tooltip: {
                    callbacks: {
                        label: ctx => ` ${ctx.raw.toFixed(2)}% — ${data[ctx.dataIndex].categoria}`
                    }
                }
            },
            scales: {
                x: { title: { display: true, text: 'σ anualizada (%)' } },
            }
        }
    });

    // Tabla de clasificación
    const tabla = document.getElementById('tabla-riesgo');
    tabla.innerHTML = `<thead><tr><th>Símbolo</th><th>σ anual</th><th>Retorno</th><th>Categoría</th></tr></thead>`;
    const tbody = tabla.createTBody();
    data.forEach(d => {
        const tr = tbody.insertRow();
        const badge = `<span class="badge-${d.categoria.toLowerCase()}">${d.categoria}</span>`;
        tr.innerHTML = `
            <td><strong>${d.simbolo}</strong></td>
            <td>${d.volAnualizada.toFixed(2)}%</td>
            <td>${d.retornoAcumulado >= 0 ? '+' : ''}${d.retornoAcumulado.toFixed(2)}%</td>
            <td>${badge}</td>`;
    });
}

// ── TAB: Comparar Activos (Similitud) ────────────────────────────────────────

/* Gráfico de comparación (referencia global para poder destruirlo al actualizar) */
let similitudChart = null;
/* Datos del último par comparado (para el toggle precios↔retornos) */
let similitudData  = null;

/** Llama al endpoint y renderiza el gráfico + resultados para el par seleccionado. */
async function compararActivos() {
    const symA  = document.getElementById('sim-symbol-a').value;
    const symB  = document.getElementById('sim-symbol-b').value;
    const vista = document.getElementById('sim-vista').value;

    if (symA === symB) {
        alert('Selecciona dos activos diferentes.');
        return;
    }

    // Llamar al endpoint de comparación detallada
    similitudData = await fetchJSON(`/api/similarity/${symA}/${symB}`);

    // Mostrar el área de resultados
    document.getElementById('sim-contenido').style.display = 'block';

    renderSimilitudChart(similitudData, vista);
    renderResultadosSimilitud(similitudData);
}

/**
 * Renderiza el gráfico de líneas con las dos series temporales.
 *
 * @param data   respuesta del endpoint /api/similarity/{A}/{B}
 * @param vista  "norm" = precios normalizados Z-score | "ret" = retornos diarios (%)
 */
function renderSimilitudChart(data, vista) {
    const ctx = document.getElementById('chart-similitud').getContext('2d');
    if (similitudChart) similitudChart.destroy();

    const esNorm = vista === 'norm';

    // Seleccionar los datos según la vista elegida
    const serieA = esNorm ? data.normA : data.retornosA;
    const serieB = esNorm ? data.normB : data.retornosB;

    document.getElementById('sim-titulo-chart').textContent =
        `${data.simboloA} vs ${data.simboloB} — ${esNorm ? 'Precios normalizados (Z-score)' : 'Retornos diarios (%)'}`;
    document.getElementById('sim-subtitulo-chart').textContent =
        `Últimos ${data.diasGrafico} días hábiles · ${data.nObservaciones} días usados en los cálculos`;

    similitudChart = new Chart(ctx, {
        type: 'line',
        data: {
            labels: data.fechas,
            datasets: [
                {
                    label: data.simboloA,
                    data: serieA,
                    borderColor: '#0d6efd',
                    backgroundColor: 'rgba(13,110,253,0.08)',
                    borderWidth: 1.5,
                    pointRadius: 0,
                    tension: 0,
                    fill: false,
                    spanGaps: true,
                },
                {
                    label: data.simboloB,
                    data: serieB,
                    borderColor: '#fd7e14',
                    backgroundColor: 'rgba(253,126,20,0.08)',
                    borderWidth: 1.5,
                    pointRadius: 0,
                    tension: 0,
                    fill: false,
                    spanGaps: true,
                }
            ]
        },
        options: {
            responsive: true, maintainAspectRatio: false,
            plugins: { legend: { display: true } },
            scales: {
                x: {
                    ticks: {
                        maxTicksLimit: 12,
                        maxRotation: 0,
                        // Mostrar solo año-mes para no saturar el eje
                        callback: (val, idx, ticks) => {
                            const fecha = data.fechas[idx];
                            return fecha ? fecha.substring(0, 7) : '';
                        }
                    }
                },
                y: {
                    title: {
                        display: true,
                        text: esNorm ? 'Z-score (unidades de desviación estándar)' : 'Retorno diario (%)'
                    }
                }
            }
        }
    });
}

/**
 * Genera las 4 tarjetas de resultados de similitud con interpretación en lenguaje natural.
 */
function renderResultadosSimilitud(data) {
    const contenedor = document.getElementById('sim-resultados');

    /* Función auxiliar para generar el texto de interpretación */
    const interpretarEuclid = v => v > 0.7 ? '🟢 Alta similitud de forma' : v > 0.4 ? '🟡 Similitud moderada' : '🔴 Formas distintas';
    const interpretarPearson = v => {
        if (v > 0.8)  return '🟢 Correlación muy fuerte (+)';
        if (v > 0.5)  return '🟢 Correlación positiva moderada';
        if (v > 0.1)  return '🟡 Correlación positiva débil';
        if (v > -0.1) return '⚪ Sin correlación lineal';
        if (v > -0.5) return '🔴 Correlación negativa moderada';
        return '🔴 Correlación negativa fuerte';
    };
    const interpretarDTW = v => v < 0.002 ? '🟢 Muy similar (casi idéntico)' : v < 0.01 ? '🟡 Similitud moderada' : '🔴 Patrones distintos';
    const interpretarCoseno = v => interpretarPearson(v); // misma escala [-1,1]

    // "norm" = Z-score de precios · "ret" = retornos diarios
    // Euclidiana opera sobre Z-score; Pearson/DTW/Coseno sobre retornos
    const algoritmos = [
        {
            icono: '📐', nombre: 'Euclidiana',
            valor: data.similitudEuclidiana, formato: v => v.toFixed(4),
            interpreta: interpretarEuclid,
            rango: 'Rango: (0, 1]  · 1 = idéntico',
            complejidad: 'O(n)', colorBadge: 'bg-primary',
            vista: 'norm',
            etiquetaVista: 'Precios normalizados (Z-score)'
        },
        {
            icono: '📊', nombre: 'Pearson',
            valor: data.pearson, formato: v => (v >= 0 ? '+' : '') + v.toFixed(4),
            interpreta: interpretarPearson,
            rango: 'Rango: [-1, 1]  · +1 = perfecta positiva',
            complejidad: 'O(n)', colorBadge: 'bg-success',
            vista: 'ret',
            etiquetaVista: 'Retornos diarios (%)'
        },
        {
            icono: '⏱', nombre: 'DTW',
            valor: data.dtwDistancia, formato: v => v.toFixed(4),
            interpreta: interpretarDTW,
            rango: 'Rango: [0, ∞)  · 0 = idéntico',
            complejidad: 'O(n·w)', colorBadge: 'bg-warning text-dark',
            vista: 'ret',
            etiquetaVista: 'Retornos diarios (%)'
        },
        {
            icono: '🎯', nombre: 'Coseno',
            valor: data.coseno, formato: v => (v >= 0 ? '+' : '') + v.toFixed(4),
            interpreta: interpretarCoseno,
            rango: 'Rango: [-1, 1]  · +1 = mismo ángulo vectorial',
            complejidad: 'O(n)', colorBadge: 'bg-info',
            vista: 'ret',
            etiquetaVista: 'Retornos diarios (%)'
        }
    ];

    // Vista inicial: la que corresponde al primer algoritmo (Euclidiana → norm)
    const vistaActual = document.getElementById('sim-vista').value;

    contenedor.innerHTML = algoritmos.map((a, idx) => `
        <div class="card mb-2 p-3 algoritmo-card"
             id="card-algo-${idx}"
             style="cursor:pointer; border: 2px solid ${a.vista === vistaActual ? 'var(--bs-primary)' : 'transparent'};"
             onclick="seleccionarAlgoritmo(${idx})">
            <div class="d-flex justify-content-between align-items-center">
                <span class="fw-bold">${a.icono} ${a.nombre}</span>
                <span class="badge ${a.colorBadge}">${a.complejidad}</span>
            </div>
            <div class="fs-4 fw-bold text-center my-1">${a.formato(a.valor)}</div>
            <div class="small text-center">${a.interpreta(a.valor)}</div>
            <div class="text-muted" style="font-size:10px;text-align:center">${a.rango}</div>
            <div class="text-center mt-1" style="font-size:10px;color:#6c757d;">
                📊 Usa: <em>${a.etiquetaVista}</em>
            </div>
        </div>
    `).join('');

    // Guardar la lista de algoritmos en el DOM para poder acceder desde seleccionarAlgoritmo()
    contenedor.dataset.algoritmos = JSON.stringify(algoritmos.map(a => a.vista));
}

/**
 * Al hacer clic en una tarjeta de algoritmo:
 * 1. Resalta esa tarjeta con borde azul y desactiva las demás
 * 2. Cambia la gráfica a la vista que corresponde a ese algoritmo
 */
function seleccionarAlgoritmo(idx) {
    const contenedor = document.getElementById('sim-resultados');
    const vistas = JSON.parse(contenedor.dataset.algoritmos || '[]');
    const vistaElegida = vistas[idx];

    // Resaltar la tarjeta seleccionada
    document.querySelectorAll('.algoritmo-card').forEach((card, i) => {
        card.style.border = i === idx
            ? '2px solid var(--bs-primary)'
            : '2px solid transparent';
    });

    // Actualizar el selector de vista para mantener coherencia
    document.getElementById('sim-vista').value = vistaElegida;

    // Re-renderizar la gráfica con la vista del algoritmo seleccionado
    if (similitudData) renderSimilitudChart(similitudData, vistaElegida);
}

/* Actualizar el gráfico al cambiar la vista sin re-consultar el servidor */
document.addEventListener('DOMContentLoaded', () => {
    document.getElementById('sim-vista')?.addEventListener('change', () => {
        if (similitudData) {
            renderSimilitudChart(similitudData, document.getElementById('sim-vista').value);
        }
    });
});

// ── Modal y ejecución del ETL ─────────────────────────────────────────────────

/* Referencia al objeto modal de Bootstrap (se inicializa la primera vez que se abre) */
let modalEtl = null;
/* Referencia al intervalo de polling del ETL para poder cancelarlo */
let etlPollingInterval = null;

/** Abre el modal del ETL y lo prepara en estado inicial. */
function abrirModalEtl() {
    // Inicializar el modal de Bootstrap la primera vez
    if (!modalEtl) {
        modalEtl = new bootstrap.Modal(document.getElementById('modalEtl'));
    }
    // Resetear el estado visual del modal
    document.getElementById('etl-progreso').style.display  = 'none';
    document.getElementById('etl-error').style.display     = 'none';
    document.getElementById('btn-iniciar-etl').disabled    = false;
    document.getElementById('btn-cerrar-modal').disabled   = false;
    document.getElementById('chk-forzar').disabled         = false;
    document.getElementById('etl-estado-txt').textContent  = 'Procesando...';
    modalEtl.show();
}

/**
 * Envía la petición POST /api/etl/ejecutar y monitorea el progreso
 * consultando /api/status cada 3 segundos hasta que ready=true.
 */
async function iniciarEtl() {
    const forzar = document.getElementById('chk-forzar').checked;

    // Bloquear los controles del modal para evitar doble clic
    document.getElementById('btn-iniciar-etl').disabled  = true;
    document.getElementById('btn-cerrar-modal').disabled = true;
    document.getElementById('chk-forzar').disabled       = true;
    document.getElementById('etl-progreso').style.display = 'block';
    document.getElementById('etl-error').style.display    = 'none';

    try {
        // Enviar la petición al backend para iniciar el ETL en segundo plano
        const result = await fetch(`/api/etl/ejecutar?forzar=${forzar}`, { method: 'POST' });
        const data   = await result.json();

        if (!result.ok) {
            // El servidor rechazó la petición (ej: ya hay un ETL corriendo)
            mostrarErrorEtl(data.mensaje || 'Error al iniciar el ETL');
            return;
        }

        // ETL iniciado: comenzar a consultar el estado cada 3 segundos
        document.getElementById('etl-estado-txt').textContent =
            forzar ? '⬇️ Descargando datos desde Twelve Data (~3 min)...'
                   : '⚙️ Procesando con datos del caché (~30 seg)...';

        etlPollingInterval = setInterval(async () => {
            const status = await fetchJSON('/api/status');

            if (status.etlError) {
                // El ETL falló: mostrar error y desbloquear modal
                clearInterval(etlPollingInterval);
                mostrarErrorEtl(status.etlError);
                return;
            }

            if (status.ready && !status.etlEnEjecucion) {
                // ETL completado exitosamente
                clearInterval(etlPollingInterval);
                document.getElementById('etl-estado-txt').textContent = '✅ ¡Completado!';

                // Esperar 1 segundo para que el usuario vea el mensaje, luego recargar
                setTimeout(() => {
                    if (modalEtl) modalEtl.hide();
                    // Recargar la página para que los nuevos datos se muestren
                    window.location.reload();
                }, 1500);
            }
        }, 3000);

    } catch (e) {
        mostrarErrorEtl('Error de conexión: ' + e.message);
    }
}

/** Muestra el mensaje de error en el modal y rehabilita los botones. */
function mostrarErrorEtl(mensaje) {
    document.getElementById('etl-progreso').style.display = 'none';
    document.getElementById('etl-error').style.display    = 'block';
    document.getElementById('etl-error').textContent      = '❌ ' + mensaje;
    document.getElementById('btn-cerrar-modal').disabled  = false;
}

// ── Exportación PDF (jsPDF + AutoTable) ──────────────────────────────────────

/* Metadatos de los 22 activos: [nombre, categoría, justificación] */
const ASSET_META = {
    EC:   ['Ecopetrol S.A.',                      'ADR Colombia',              'Empresa petrolera estatal colombiana'],
    CIB:  ['Bancolombia S.A.',                     'ADR Colombia',              'Banco mas grande de Colombia'],
    AVAL: ['Grupo Aval Acciones y Valores',         'ADR Colombia',              'Holding financiero colombiano'],
    ILF:  ['iShares Latin America 40 ETF',          'ETF Latinoamerica',         'Referencia regional; incluye acciones colombianas'],
    EWZ:  ['iShares MSCI Brazil ETF',               'ETF Latinoamerica',         'Proxy del mercado bursatil brasileno'],
    ARGT: ['Global X MSCI Argentina ETF',           'ETF Latinoamerica',         'Proxy del mercado argentino'],
    VOO:  ['Vanguard S&P 500 ETF',                  'ETF Indice Amplio',         'Referencia del S&P 500, bajo costo (0.03%)'],
    SPY:  ['SPDR S&P 500 ETF Trust',                'ETF Indice Amplio',         'ETF mas liquido del mundo; referencia global'],
    QQQ:  ['Invesco QQQ Trust (Nasdaq-100)',         'ETF Indice Amplio',         'Exposicion al sector tecnologico (Nasdaq)'],
    IVV:  ['iShares Core S&P 500 ETF',              'ETF Indice Amplio',         'Alternativa a SPY con menor costo operativo'],
    VTI:  ['Vanguard Total Stock Market ETF',        'ETF Indice Amplio',         'Mercado total EE.UU. (mas de 3900 acciones)'],
    DIA:  ['SPDR Dow Jones Industrial Average ETF',  'ETF Indice Amplio',         'Referencia del DJIA (30 blue chips)'],
    IEMG: ['iShares Core MSCI Emerging Markets ETF', 'ETF Indice Amplio',         'Mercados emergentes; incluye Colombia via ILF'],
    GLD:  ['SPDR Gold Shares',                       'Renta Fija / Mat. Primas',  'Activo refugio y cobertura de inflacion'],
    TLT:  ['iShares 20+ Year Treasury Bond ETF',     'Renta Fija / Mat. Primas',  'Bonos largo plazo EE.UU.; activo defensivo'],
    EMB:  ['iShares JP Morgan USD EM Bond ETF',      'Renta Fija / Mat. Primas',  'Bonos soberanos de mercados emergentes'],
    XLF:  ['Financial Select Sector SPDR',           'ETF Sectorial',             'Sector financiero (bancos y seguros)'],
    XLE:  ['Energy Select Sector SPDR',              'ETF Sectorial',             'Sector energetico; alta correlacion con EC'],
    XLK:  ['Technology Select Sector SPDR',          'ETF Sectorial',             'Tecnologia; alta correlacion con QQQ'],
    XLV:  ['Health Care Select Sector SPDR',         'ETF Sectorial',             'Salud; baja correlacion con energia'],
    XLY:  ['Consumer Discretionary Select SPDR',     'ETF Sectorial',             'Consumo discrecional; sensible al ciclo economico'],
    XLU:  ['Utilities Select Sector SPDR',           'ETF Sectorial',             'Servicios publicos; comportamiento defensivo'],
};

async function exportPDF() {
    const btn = document.querySelector('[onclick="exportPDF()"]');
    if (btn) { btn.disabled = true; btn.textContent = '⏳ Generando PDF...'; }

    try {
        const ventana = document.getElementById('select-ventana')?.value || 3;

        // ── Pre-renderizar gráficas si aún no se han cargado ──
        const tabR = document.getElementById('tab-riesgo');
        const tabP = document.getElementById('tab-patrones');
        const dispR = tabR.style.display;
        const dispP = tabP.style.display;
        tabR.style.display = 'block';
        tabP.style.display = 'block';
        if (!volatilityChart) await loadRiesgo();
        await loadPatrones(ventana);
        await sleep(250); // dar tiempo al canvas para pintar

        const canvasVol = document.getElementById('chart-volatility');
        const canvasPat = document.getElementById('chart-patrones');
        let imgVol = null, imgPat = null;
        try { imgVol = canvasVol?.toDataURL('image/png'); } catch(e) {}
        try { imgPat = canvasPat?.toDataURL('image/png'); } catch(e) {}
        tabR.style.display = dispR;
        tabP.style.display = dispP;

        // ── Obtener datos ──
        const [volatility, patterns, assets, similarity, pearsonMatrix] = await Promise.all([
            fetchJSON('/api/volatility'),
            fetchJSON(`/api/patterns?ventana=${ventana}`),
            fetchJSON('/api/assets'),
            fetchJSON('/api/similarity'),
            fetchJSON('/api/pearson-matrix'),
        ]);

        const { jsPDF } = window.jspdf;
        const doc  = new jsPDF({ orientation: 'portrait', unit: 'mm', format: 'a4' });
        const PW   = 210;
        const M    = 15;
        const W    = PW - 2 * M;   // 180 mm útiles
        const SAFE = 270;           // y máxima antes de nueva página
        const fecha = new Date().toLocaleDateString('es-CO',
            { year: 'numeric', month: 'long', day: 'numeric' });

        // ── Helper: cabecera de sección ──
        const seccion = (titulo, y) => {
            if (y > SAFE) { doc.addPage(); y = 18; }
            doc.setFillColor(13, 110, 253);
            doc.roundedRect(M, y, W, 8, 1, 1, 'F');
            doc.setTextColor(255, 255, 255);
            doc.setFontSize(10); doc.setFont('helvetica', 'bold');
            doc.text(titulo, M + 3, y + 5.5);
            doc.setTextColor(0, 0, 0); doc.setFont('helvetica', 'normal');
            return y + 11;
        };

        // ── Helper: párrafo (texto fluido) ──
        const parrafo = (texto, y) => {
            doc.setFontSize(8.5); doc.setFont('helvetica', 'normal');
            const lineas = doc.splitTextToSize(texto, W);
            doc.text(lineas, M, y);
            return y + lineas.length * 4.3 + 2;
        };

        // ── Helper: imagen de canvas con altura proporcional, máx 90 mm ──
        const addChart = (imgData, canvas, y) => {
            if (!imgData || !canvas) return y;
            const asp = canvas.height / canvas.width;
            const h   = Math.min(W * asp, 90);
            if (y + h > SAFE) { doc.addPage(); y = 18; }
            doc.addImage(imgData, 'PNG', M, y, W, h);
            return y + h + 5;
        };

        // ── Estilo base ──
        const BASE = {
            theme: 'striped',
            headStyles: { fillColor: [13, 110, 253], fontSize: 8.5, fontStyle: 'bold', textColor: 255 },
            styles:     { fontSize: 8, cellPadding: 2, overflow: 'linebreak', minCellHeight: 6 },
            margin:     { left: M, right: M },
            tableWidth: W,
        };

        // ════════════════════════════════════════════════════
        // ENCABEZADO GLOBAL
        // ════════════════════════════════════════════════════
        doc.setFontSize(14); doc.setFont('helvetica', 'bold');
        doc.setTextColor(13, 110, 253);
        doc.text('Dashboard Bursatil - Analisis de Algoritmos 2026-1', M, 18);
        doc.setFontSize(8.5); doc.setFont('helvetica', 'normal');
        doc.setTextColor(90, 90, 90);
        doc.text(`Universidad del Quindio  |  ${fecha}  |  ${assets.length} activos  |  5 anos de datos`, M, 24);
        doc.setDrawColor(13, 110, 253); doc.setLineWidth(0.4);
        doc.line(M, 27, PW - M, 27);
        doc.setTextColor(0, 0, 0);
        let y = 33;

        // ════════════════════════════════════════════════════
        // SECCION 1 — ETL
        // ════════════════════════════════════════════════════
        y = seccion('Seccion 1: Pipeline ETL - Portafolio de Activos', y);
        y = parrafo(
            'El pipeline ETL descarga datos historicos OHLCV (Open, High, Low, Close, Volume) ' +
            'de los ultimos 5 anos para 22 activos desde la API Twelve Data (800 peticiones/dia ' +
            'en tier gratuito). Los datos se almacenan en cache local (CSV) para evitar ' +
            're-descargas. El portafolio cubre: ADRs colombianos, ETFs latinoamericanos, ' +
            'indices amplios de EE.UU., renta fija, materias primas y ETFs sectoriales, ' +
            'permitiendo analizar correlaciones entre distintas clases de activos.', y);

        doc.autoTable({
            ...BASE,
            startY: y,
            head: [['Simbolo', 'Nombre / Instrumento', 'Categoria', 'Justificacion']],
            body: assets.map(s => {
                const m = ASSET_META[s] || [s, '-', '-'];
                return [s, m[0], m[1], m[2]];
            }),
            styles: { ...BASE.styles, fontSize: 7.5 },
            // 14 + 55 + 40 + 71 = 180
            columnStyles: {
                0: { cellWidth: 14, fontStyle: 'bold' },
                1: { cellWidth: 55 },
                2: { cellWidth: 40 },
                3: { cellWidth: 71 },
            },
        });
        y = doc.lastAutoTable.finalY + 10;

        // ════════════════════════════════════════════════════
        // SECCION 2 — CLASIFICACION DE RIESGO
        // ════════════════════════════════════════════════════
        y = seccion('Seccion 2: Clasificacion de Riesgo por Volatilidad Historica', y);
        y = parrafo(
            'Volatilidad anualizada: sigma_a = sigma_d x sqrt(252), donde sigma_d es la ' +
            'desviacion estandar de retornos diarios (correccion de Bessel, n-1). ' +
            'Clasificacion: Conservador (sigma_a < 20%), Moderado (20-35%), Agresivo (>=35%). ' +
            'Ordenados de menor a mayor riesgo.', y);

        doc.autoTable({
            ...BASE,
            startY: y,
            head: [['Simbolo', 'sigma Diaria', 'sigma Anual', 'Retorno Acum.', 'Categoria']],
            body: volatility.map(d => [
                d.simbolo,
                d.desviacionDiaria.toFixed(2) + '%',
                d.volAnualizada.toFixed(2) + '%',
                (d.retornoAcumulado >= 0 ? '+' : '') + d.retornoAcumulado.toFixed(2) + '%',
                d.categoria,
            ]),
            // 24 + 30 + 30 + 36 + 60 = 180
            columnStyles: {
                0: { cellWidth: 24, fontStyle: 'bold' },
                1: { cellWidth: 30 },
                2: { cellWidth: 30 },
                3: { cellWidth: 36 },
                4: { cellWidth: 60 },
            },
            didParseCell: data => {
                if (data.column.index === 4 && data.section === 'body') {
                    data.cell.styles.fontStyle = 'bold';
                    data.cell.styles.textColor =
                        data.cell.raw === 'Conservador' ? [25, 135, 84] :
                        data.cell.raw === 'Moderado'    ? [180, 90,  0] : [180, 30, 30];
                }
            },
        });
        y = doc.lastAutoTable.finalY + 5;

        // Gráfico de volatilidad debajo de la tabla
        y = addChart(imgVol, canvasVol, y);
        y += 5;

        // ════════════════════════════════════════════════════
        // SECCION 3 — PATRONES DETECTADOS (SLIDING WINDOW)
        // ════════════════════════════════════════════════════
        y = seccion(`Seccion 3: Patrones Detectados - Ventana Deslizante (W = ${ventana} dias)`, y);
        y = parrafo(
            `P1 - Racha alcista: W=${ventana} dias consecutivos con close[t] > close[t-1] en todos. ` +
            `P2 - Cluster volatil: W=${ventana} dias con |retorno| > 1.5% en todos. ` +
            'Recorre (n-W+1) ventanas con salida anticipada (break al primer dia que no cumple). ' +
            'Complejidad: O(n x W) peor caso, O(n) promedio. ' +
            'Frecuencia relativa = ocurrencias / total_ventanas x 100.', y);

        const patSort = [...patterns].sort((a, b) => b.freqRelP1 - a.freqRelP1);
        doc.autoTable({
            ...BASE,
            startY: y,
            head: [['Simbolo', 'N dias', 'P1 ocurr.', 'P1 (%)', 'P2 ocurr.', 'P2 (%)']],
            body: patSort.map(p => [
                p.simbolo, p.nDias,
                p.frecuenciaP1, p.freqRelP1.toFixed(2) + '%',
                p.frecuenciaP2, p.freqRelP2.toFixed(2) + '%',
            ]),
            // 26 + 26 + 32 + 32 + 32 + 32 = 180
            columnStyles: {
                0: { cellWidth: 26, fontStyle: 'bold' },
                1: { cellWidth: 26 },
                2: { cellWidth: 32 },
                3: { cellWidth: 32 },
                4: { cellWidth: 32 },
                5: { cellWidth: 32 },
            },
        });
        y = doc.lastAutoTable.finalY + 5;

        // Gráfico de patrones debajo de la tabla
        y = addChart(imgPat, canvasPat, y);
        y += 5;

        // ════════════════════════════════════════════════════
        // SECCION 4 — MAPA DE CORRELACIONES (HEATMAP)
        // ════════════════════════════════════════════════════
        y = seccion('Seccion 4: Mapa de Correlaciones (Pearson) - Top y Bottom Pares', y);
        y = parrafo(
            'Correlacion de Pearson calculada sobre retornos diarios para los C(22,2) = 231 pares. ' +
            'Se muestran los 12 pares mas correlacionados y los 6 menos correlacionados. ' +
            'Valores cercanos a +1 indican movimiento sincronizado; cercanos a -1, movimiento inverso.', y);

        const simSorted = [...similarity].sort((a, b) => b.pearson - a.pearson);
        const topPares  = simSorted.slice(0, 5);
        const botPares  = simSorted.slice(-5).reverse();

        // Subtitulo top
        doc.setFontSize(8); doc.setFont('helvetica', 'bold');
        doc.setTextColor(25, 135, 84);
        doc.text('Pares mas correlacionados (Pearson alto):', M, y);
        y += 4;
        doc.setTextColor(0, 0, 0);

        doc.autoTable({
            ...BASE,
            startY: y,
            head: [['Par de Activos', 'Pearson', 'Coseno', 'DTW dist.', 'Euclid. sim.']],
            body: topPares.map(p => [
                `${p.simboloA} vs ${p.simboloB}`,
                (p.pearson >= 0 ? '+' : '') + p.pearson.toFixed(4),
                (p.coseno  >= 0 ? '+' : '') + p.coseno.toFixed(4),
                p.dtwDistancia.toFixed(4),
                p.similitudEuclidiana !== undefined
                    ? p.similitudEuclidiana.toFixed(4)
                    : '-',
            ]),
            // 54 + 32 + 32 + 32 + 30 = 180
            columnStyles: {
                0: { cellWidth: 54, fontStyle: 'bold' },
                1: { cellWidth: 32 },
                2: { cellWidth: 32 },
                3: { cellWidth: 32 },
                4: { cellWidth: 30 },
            },
        });
        y = doc.lastAutoTable.finalY + 4;

        doc.setFontSize(8); doc.setFont('helvetica', 'bold');
        doc.setTextColor(180, 30, 30);
        doc.text('Pares menos correlacionados (Pearson bajo):', M, y);
        y += 4;
        doc.setTextColor(0, 0, 0);

        doc.autoTable({
            ...BASE,
            startY: y,
            head: [['Par de Activos', 'Pearson', 'Coseno', 'DTW dist.', 'Euclid. sim.']],
            body: botPares.map(p => [
                `${p.simboloA} vs ${p.simboloB}`,
                (p.pearson >= 0 ? '+' : '') + p.pearson.toFixed(4),
                (p.coseno  >= 0 ? '+' : '') + p.coseno.toFixed(4),
                p.dtwDistancia.toFixed(4),
                p.similitudEuclidiana !== undefined
                    ? p.similitudEuclidiana.toFixed(4)
                    : '-',
            ]),
            columnStyles: {
                0: { cellWidth: 54, fontStyle: 'bold' },
                1: { cellWidth: 32 },
                2: { cellWidth: 32 },
                3: { cellWidth: 32 },
                4: { cellWidth: 30 },
            },
        });
        y = doc.lastAutoTable.finalY + 10;

        // ════════════════════════════════════════════════════
        // MAPA DE CALOR — página apaisada (landscape A4)
        // ════════════════════════════════════════════════════
        doc.addPage('a4', 'landscape');
        // En landscape: ancho = 297 mm, alto = 210 mm
        const LW = 297, LH = 210, LM = 8;
        const lerpC = (a, b, t) => Math.round(a + (b - a) * t);

        // Título
        doc.setFontSize(11); doc.setFont('helvetica', 'bold');
        doc.setTextColor(13, 110, 253);
        doc.text('Seccion 4b: Mapa de Calor — Matriz de Correlacion de Pearson (22 x 22)', LM, 13);
        doc.setFontSize(7.5); doc.setFont('helvetica', 'normal');
        doc.setTextColor(90, 90, 90);
        doc.text(
            'Calculada sobre retornos diarios. Azul = correlacion positiva · Rojo = correlacion negativa · Blanco = sin relacion.',
            LM, 18);
        doc.setDrawColor(13, 110, 253); doc.setLineWidth(0.3);
        doc.line(LM, 20, LW - LM, 20);
        doc.setTextColor(0, 0, 0);

        const { symbols: matSymbols, matrix } = pearsonMatrix;
        const nSym   = matSymbols.length;  // 22
        const colW   = 12;                 // ancho de cada columna de dato (mm)
        const rowH   = 12;                 // ancho de la columna de etiqueta de fila (mm)
        // rowH (etiqueta) + 22 * colW = 12 + 264 = 276 mm ← entra en 297-2*8=281 útiles

        const startX = LM + rowH;         // X donde empiezan las columnas de datos
        const startY = 24;                 // Y donde empieza la cuadrícula

        // ── Encabezados de columna (símbolos en diagonal para ahorrar espacio) ──
        doc.setFontSize(5.5); doc.setFont('helvetica', 'bold');
        for (let j = 0; j < nSym; j++) {
            const cx = startX + j * colW + colW / 2;
            const cy = startY - 1;
            doc.saveGraphicsState();
            doc.text(matSymbols[j], cx, cy, { angle: 55, align: 'right' });
            doc.restoreGraphicsState();
        }

        // ── Filas de la matriz ──
        for (let i = 0; i < nSym; i++) {
            const rowY = startY + i * rowH;

            // Etiqueta de fila
            doc.setFontSize(5.5); doc.setFont('helvetica', 'bold');
            doc.setTextColor(0, 0, 0);
            doc.text(matSymbols[i], LM + rowH - 1, rowY + rowH * 0.65, { align: 'right' });

            for (let j = 0; j < nSym; j++) {
                const val  = matrix[i][j];
                const t    = Math.max(-1, Math.min(1, val));
                let cr, cg, cb;
                if (t >= 0) {
                    cr = lerpC(255, 13, t); cg = lerpC(255, 110, t); cb = lerpC(255, 253, t);
                } else {
                    const u = -t;
                    cr = lerpC(255, 220, u); cg = lerpC(255, 53, u); cb = lerpC(255, 69, u);
                }
                const cellX = startX + j * colW;

                // Fondo de celda
                doc.setFillColor(cr, cg, cb);
                doc.rect(cellX, rowY, colW, rowH, 'F');

                // Borde tenue
                doc.setDrawColor(220, 220, 220); doc.setLineWidth(0.1);
                doc.rect(cellX, rowY, colW, rowH, 'S');

                // Texto del valor
                doc.setFontSize(4.5);
                doc.setTextColor(Math.abs(t) > 0.5 ? 255 : 40, Math.abs(t) > 0.5 ? 255 : 40, Math.abs(t) > 0.5 ? 255 : 40);
                doc.text(val.toFixed(2), cellX + colW / 2, rowY + rowH * 0.65, { align: 'center' });
            }
        }

        // Volver a portrait para la siguiente sección
        doc.addPage('a4', 'portrait');
        y = 18;

        // ════════════════════════════════════════════════════
        // SECCION 5 — TODOS LOS ALGORITMOS IMPLEMENTADOS
        // ════════════════════════════════════════════════════
        y = seccion('Seccion 5: Algoritmos Implementados — Complejidad T(n) y E(n)', y);
        y = parrafo(
            'Resumen de todos los algoritmos usados en el proyecto, agrupados por proposito. ' +
            'n = numero de registros del activo (~1300 dias), w = tamano de ventana (fijo o banda). ' +
            'T(n) = complejidad temporal, E(n) = complejidad espacial.', y);

        // Sub-encabezado grupo 1
        doc.setFontSize(8); doc.setFont('helvetica', 'bold');
        doc.setTextColor(80, 80, 80);
        doc.text('Grupo A: Procesamiento de datos y analisis', M, y);
        y += 4; doc.setTextColor(0,0,0);

        doc.autoTable({
            ...BASE,
            startY: y,
            styles: { ...BASE.styles, fontSize: 7.5 },
            head: [['Algoritmo', 'Uso en el proyecto', 'Formula / Descripcion', 'T(n)', 'E(n)']],
            body: [
                [
                    'Retornos diarios',
                    'Pre-proc. similitud\ny volatilidad',
                    'r_t = (c_t - c_{t-1}) / c_{t-1}',
                    'O(n)', 'O(n)',
                ],
                [
                    'Normalizacion Z-score',
                    'Pre-proc. Euclidiana\n(comparar formas)',
                    'z_i = (x_i - media) / desv_std',
                    'O(n)', 'O(n)',
                ],
                [
                    'Volatilidad historica\nanualizada',
                    'Clasificacion de\nriesgo por activo',
                    'sigma_a = sigma_d x sqrt(252)\nsigma_d = desv. std. retornos (Bessel)',
                    'O(n)', 'O(1)',
                ],
                [
                    'SMA - Suma deslizante',
                    'Media movil en\ngrafico de velas',
                    'SMA_t = suma_t / w\nsuma_t = suma_{t-1} + c_t - c_{t-w}',
                    'O(n)', 'O(w)',
                ],
                [
                    'Ventana deslizante\n(Sliding Window)',
                    'Deteccion patrones\nP1 y P2',
                    'Recorre (n-W+1) ventanas.\nBreak al primer dia que no cumple.',
                    'O(n x w)*', 'O(1)',
                ],
                [
                    'Interpolacion lineal\n(lerp)',
                    'Colores del\nmapa de calor',
                    'lerp(a, b, t) = a + (b - a) x t\nt en [0,1]',
                    'O(1)', 'O(1)',
                ],
            ],
            // 38 + 38 + 70 + 17 + 17 = 180
            columnStyles: {
                0: { cellWidth: 38, fontStyle: 'bold' },
                1: { cellWidth: 38 },
                2: { cellWidth: 70 },
                3: { cellWidth: 17 },
                4: { cellWidth: 17 },
            },
        });
        y = doc.lastAutoTable.finalY + 5;

        doc.setFontSize(8); doc.setFont('helvetica', 'bold');
        doc.setTextColor(80, 80, 80);
        doc.text('Grupo B: Algoritmos de similitud entre series temporales (231 pares)', M, y);
        y += 4; doc.setTextColor(0,0,0);

        doc.autoTable({
            ...BASE,
            startY: y,
            styles: { ...BASE.styles, fontSize: 7.5 },
            head: [['Algoritmo', 'Tipo', 'Formula / Descripcion', 'T(n)', 'E(n)', 'Rango']],
            body: [
                [
                    'Dist. Euclidiana\n(+Z-score)',
                    'Distancia\nvectorial',
                    'd = sqrt( sum((z_xi - z_yi)^2) )\ns = 1 / (1 + d)',
                    'O(n)', 'O(n)',
                    '(0, 1]\n1 = idem.',
                ],
                [
                    'Correlacion\nde Pearson',
                    'Correlacion\nlineal',
                    'r = cov(Rx, Ry) / (sigma_x x sigma_y)\nSobre retornos diarios',
                    'O(n)', 'O(1)',
                    '[-1, 1]\n+1 = pos.',
                ],
                [
                    'DTW con banda\nSakoe-Chiba',
                    'Alineamiento\nelastico',
                    'DTW[i][j] = |ri - rj| +\nmin(DTW[i-1][j], DTW[i][j-1],\n    DTW[i-1][j-1]);  |i-j| <= w',
                    'O(n x w)', 'O(n x w)',
                    '[0, inf)\n0 = idem.',
                ],
                [
                    'Similitud\nCoseno',
                    'Angulo\nvectorial',
                    'cos(T) = (X . Y) / (||X|| x ||Y||)\nUna sola pasada: dot, normX, normY',
                    'O(n)', 'O(1)',
                    '[-1, 1]\n+1 = par.',
                ],
            ],
            // 36 + 24 + 68 + 18 + 18 + 16 = 180
            columnStyles: {
                0: { cellWidth: 36, fontStyle: 'bold' },
                1: { cellWidth: 24 },
                2: { cellWidth: 68 },
                3: { cellWidth: 18 },
                4: { cellWidth: 18 },
                5: { cellWidth: 16 },
            },
        });

        doc.setFontSize(7); doc.setTextColor(120);
        doc.text('* O(n x w) peor caso; O(n) promedio con salida anticipada (early exit).', M,
            doc.lastAutoTable.finalY + 4);

        // ════════════════════════════════════════════════════
        // PIE DE PAGINA EN TODAS LAS PAGINAS
        // ════════════════════════════════════════════════════
        const totalPags = doc.internal.getNumberOfPages();
        for (let i = 1; i <= totalPags; i++) {
            doc.setPage(i);
            doc.setFontSize(7.5); doc.setTextColor(150);
            doc.setDrawColor(210); doc.setLineWidth(0.3);
            doc.line(M, 289, PW - M, 289);
            doc.text(
                `Dashboard Bursatil 2026-1  |  Pagina ${i} de ${totalPags}  |  ${fecha}`,
                PW / 2, 293.5, { align: 'center' });
        }

        doc.save(`Dashboard_Bursatil_${new Date().toISOString().slice(0,10)}.pdf`);

    } finally {
        if (btn) { btn.disabled = false; btn.textContent = '📄 Exportar PDF'; }
    }
}

// ── Utilidades ────────────────────────────────────────────────────────────────
async function fetchJSON(url) {
    const r = await fetch(url);
    return r.json();
}

function formatNum(v, signed = false) {
    const s = v.toFixed(4);
    return signed && v > 0 ? '+' + s : s;
}

function sleep(ms) { return new Promise(r => setTimeout(r, ms)); }
