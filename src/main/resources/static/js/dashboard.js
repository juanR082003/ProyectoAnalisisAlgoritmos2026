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
    await poblarSelectorActivos();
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
}

// ── TAB: Resumen ──────────────────────────────────────────────────────────────
async function loadResumen() {
    const [similarity, patterns, volatility, assets] = await Promise.all([
        fetchJSON('/api/similarity'),
        fetchJSON('/api/patterns'),
        fetchJSON('/api/volatility'),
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

    // Tabla de patrones
    renderPatternsTable(patterns);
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

function renderPatternsTable(patterns) {
    const t = document.getElementById('tabla-patrones');
    t.innerHTML = `<thead><tr>
        <th>Símbolo</th>
        <th>P1 Racha Alcista</th><th>P1 (%)</th>
        <th>P2 Cluster Volátil</th><th>P2 (%)</th>
    </tr></thead>`;
    const tbody = t.createTBody();
    patterns.sort((a, b) => b.frecuenciaP1 - a.frecuenciaP1).forEach(p => {
        const tr = tbody.insertRow();
        tr.innerHTML = `
            <td><strong>${p.simbolo}</strong></td>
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
async function poblarSelectorActivos() {
    const assets = await fetchJSON('/api/assets');
    const sel = document.getElementById('select-symbol');
    assets.forEach(s => {
        const opt = document.createElement('option');
        opt.value = s; opt.textContent = s;
        sel.appendChild(opt);
    });
}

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

// ── Exportación PDF ───────────────────────────────────────────────────────────
function exportPDF() {
    // Mostrar todos los tabs antes de imprimir
    document.querySelectorAll('.tab-content-panel').forEach(p => p.style.display = 'block');
    window.print();
    // Restaurar solo el tab activo
    document.querySelectorAll('.tab-content-panel').forEach(p => p.style.display = 'none');
    document.querySelector('.tab-content-panel') && (document.querySelector('.tab-content-panel').style.display = 'block');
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
