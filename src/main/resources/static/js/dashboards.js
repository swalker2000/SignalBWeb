function clearDashboardMaps() {
  (state.dashMaps || []).forEach((item) => {
    if (item.map) item.map.remove();
  });
  state.dashMaps = [];
  state.dashCharts = [];
  state.dashTracks = {};
}

function dashboardPeriod() {
  return {
    from: state.dashFrom || localInput(Date.now() - 6 * 3600 * 1000),
    to: state.dashTo || localInput(Date.now()),
  };
}

function dashboardPdfPeriod() {
  const period = dashboardPeriod();
  const stamp = (value) => {
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? value : date.toLocaleString("ru-RU");
  };
  return `${stamp(period.from)} — ${stamp(period.to)}`;
}

function dashboardPdfNote(text) {
  return String(text || "").replace(/\s*Наведите курсор на график или карту\.?/g, "").trim();
}

function waitForPaint() {
  return new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
}

function dashboardVehicleOptions(vehicles, selected) {
  return vehicles.map((vehicle) =>
    `<option value="${vehicle.id}"${String(vehicle.id) === String(selected) ? " selected" : ""}>${esc(vehicle.plate)} · ${esc(vehicleTitle(vehicle) || vehicle.brand)}</option>`).join("");
}

function dashboardWidgetTitle(widget) {
  const car = widget.plate || widget.vehicleId;
  if (widget.type === "map") return `Карта · ${car}`;
  const axis = widget.xAxis === "distance" ? "расстояние" : "время";
  const metric = widget.metricTitle || widget.metric;
  return `${car} · ${metric} · ${axis}`;
}

function persistDashboardWidgets(widgets) {
  return api("/api/dashboards/" + state.dashId, {
    method: "PUT",
    body: JSON.stringify({ widgets }),
  });
}

function currentDashboardWidgets() {
  return (state.dashBoard?.widgets || []).map((widget) => ({
    id: widget.id,
    type: widget.type,
    vehicleId: widget.vehicleId,
    metric: widget.metric,
    xAxis: widget.xAxis,
  }));
}

panels.dashboards = async function dashboardsPanel() {
  const id = orgId();
  const vehicles = id ? await api("/api/vehicles?organizationId=" + id) : [];
  state.lists.vehicle = vehicles;
  if (state.dashId) {
    try {
      state.dashBoard = await api("/api/dashboards/" + state.dashId);
    } catch (error) {
      state.dashId = null;
      state.dashBoard = null;
      throw error;
    }
    if (String(state.dashBoard.organizationId) !== String(id)) {
      state.dashId = null;
      state.dashBoard = null;
    }
  }
  if (!state.dashId) {
    const boards = id ? await api("/api/organizations/" + id + "/dashboards") : [];
    const rows = boards.map((board) => `<tr>
      <td>${esc(board.name)}</td>
      <td>${esc(board.widgetCount)}</td>
      <td class="actions-cell">
        <button type="button" class="ghost" data-open-dash="${board.id}">Открыть</button>
        <button type="button" class="danger" data-delete-dash="${board.id}">Удалить</button>
      </td>
    </tr>`);
    return `<h1>Дашборды</h1>
      <p class="muted">Дашборды принадлежат организации и доступны всем её членам. Название внутри организации уникально.</p>
      <p><button type="button" id="create-dashboard"${id ? "" : " disabled"}>Создать дашборд</button></p>
      ${table(["Название", "Блоки", ""], rows, "dashboards")}`;
  }
  const period = dashboardPeriod();
  const widgets = state.dashBoard.widgets || [];
  const blocks = widgets.map((widget) => {
    const title = dashboardWidgetTitle(widget);
    if (widget.type === "map") {
      return `<section class="dash-widget panel">
        <div class="chart-toolbar">
          <strong>${esc(title)}</strong>
          <button type="button" class="ghost" data-remove-widget="${esc(widget.id)}">Убрать</button>
        </div>
        <div id="dash-map-${esc(widget.id)}" class="map chart-map"></div>
        <p class="muted chart-map-note" id="dash-map-note-${esc(widget.id)}"></p>
      </section>`;
    }
    return `<section class="dash-widget panel">
      <div class="chart-toolbar">
        <strong>${esc(title)}</strong>
        <button type="button" class="ghost" data-remove-widget="${esc(widget.id)}">Убрать</button>
      </div>
      <div class="chart-wrap">
        <canvas id="dash-chart-${esc(widget.id)}" class="chart"></canvas>
        <div id="dash-tip-${esc(widget.id)}" class="chart-tip" hidden></div>
      </div>
      <p class="muted" id="dash-note-${esc(widget.id)}"></p>
    </section>`;
  }).join("");
  return `<div id="dashboard-board">
      <div class="dash-pdf-header">
        <p class="kicker">Дашборд телеметрии · превью</p>
        <h1>${esc(state.dashBoard.name)}</h1>
        <p class="muted">Период: ${esc(dashboardPdfPeriod())}</p>
      </div>
      <div class="dash-head">
        <div>
          <p class="muted"><button type="button" class="ghost" id="dash-back">К списку</button></p>
          <h1>${esc(state.dashBoard.name)}</h1>
        </div>
        <button type="button" id="dash-pdf">Скачать в PDF</button>
      </div>
      <form class="form cols" id="dash-period">
        <label>С<input name="from" type="datetime-local" value="${esc(period.from)}"></label>
        <label>По<input name="to" type="datetime-local" value="${esc(period.to)}"></label>
        <button type="submit">Показать</button>
      </form>
      <div class="chart-toolbar dash-add">
        <button type="button" id="dash-add-chart"${vehicles.length ? "" : " disabled"}>Добавить график</button>
        <button type="button" class="ghost" id="dash-add-map"${vehicles.length ? "" : " disabled"}>Добавить карту</button>
      </div>
      <div class="dash-widgets">${blocks || "<p class='muted'>Добавьте график любого показания или карту автомобиля организации.</p>"}</div>
    </div>`;
};

async function drawDashboard() {
  if (!state.dashId || !state.dashBoard) return;
  clearDashboardMaps();
  const period = dashboardPeriod();
  const query = `from=${encodeURIComponent(isoFromLocal(period.from))}&to=${encodeURIComponent(isoFromLocal(period.to))}`;
  const widgets = state.dashBoard.widgets || [];
  const vehicleIds = [...new Set(widgets.map((widget) => widget.vehicleId))];
  await Promise.all(vehicleIds.map(async (vehicleId) => {
    const trackData = await api(`/api/vehicles/${vehicleId}/track?${query}`);
    state.dashTracks[vehicleId] = buildTrackIndex(trackData.points || []);
  }));
  for (const widget of widgets) {
    const track = state.dashTracks[widget.vehicleId] || [];
    if (widget.type === "map") {
      drawDashboardMap(widget, track);
      continue;
    }
    const canvas = document.getElementById("dash-chart-" + widget.id);
    if (!canvas) continue;
    const data = await api(`/api/vehicles/${widget.vehicleId}/series?metric=${encodeURIComponent(widget.metric)}&${query}`);
    const chart = prepareChart(canvas, data, data.points || [], widget.xAxis === "distance" ? "dist" : "time", track);
    chart.widget = widget;
    chart.track = track;
    chart.data = data;
    chart.rawPoints = data.points || [];
    paintChart(chart, -1);
    bindDashboardChartHover(chart, "dash-tip-" + widget.id);
    state.dashCharts.push(chart);
    const note = document.getElementById("dash-note-" + widget.id);
    const points = data.points || [];
    if (note) {
      note.textContent = points.length
        ? `${data.metric.title}: ${points.length} точек. Наведите курсор на график или карту.`
        : "За период нет точек";
    }
  }
}

function drawDashboardMap(widget, track) {
  const node = document.getElementById("dash-map-" + widget.id);
  const note = document.getElementById("dash-map-note-" + widget.id);
  if (!node || typeof L === "undefined") return;
  const map = L.map(node, { scrollWheelZoom: true });
  L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
    attribution: "&copy; OpenStreetMap",
    maxZoom: 19,
    crossOrigin: true,
  }).addTo(map);
  const latlngs = track.map((point) => [point.latitude, point.longitude]);
  if (latlngs.length > 1) L.polyline(latlngs, { color: "#5CE1E6", weight: 4 }).addTo(map);
  if (latlngs.length) {
    L.circleMarker(latlngs[0], { radius: 7, color: "#34D399", fillColor: "#34D399", fillOpacity: 0.9 }).addTo(map);
    L.circleMarker(latlngs[latlngs.length - 1], { radius: 7, color: "#FB7185", fillColor: "#FB7185", fillOpacity: 0.9 }).addTo(map);
    map.fitBounds(latlngs, { padding: [24, 24] });
  } else {
    map.setView([55.75, 37.62], 10);
  }
  const marker = L.circleMarker(latlngs[0] || [55.75, 37.62], {
    radius: 8,
    color: "#F0F7FF",
    fillColor: "#5CE1E6",
    fillOpacity: 0,
    opacity: 0,
    weight: 2,
  }).addTo(map);
  map.on("mousemove", (event) => {
    if (!track.length) return;
    let best = track[0];
    let bestDist = Infinity;
    track.forEach((point) => {
      const dist = map.latLngToContainerPoint(event.latlng).distanceTo(
        map.latLngToContainerPoint([point.latitude, point.longitude]),
      );
      if (dist < bestDist) {
        bestDist = dist;
        best = point;
      }
    });
    if (bestDist > 28) return;
    highlightDashboardPlace(best.t, null);
  });
  map.on("mouseout", () => highlightDashboardPlace(null, null));
  state.dashMaps.push({ map, marker, track, widget });
  if (note) {
    note.textContent = track.length
      ? `Маршрут за период: ${track.length} точек, ${chartTick(track[track.length - 1].dist)} км. Наведите курсор на график или карту.`
      : "За период нет точек маршрута";
  }
  setTimeout(() => map.invalidateSize(), 50);
}

function highlightDashboardPlace(time, source) {
  (state.dashMaps || []).forEach((item) => {
    const nearest = time == null ? null : nearestTrackPoint(item.track || [], time);
    if (item.marker && nearest) {
      item.marker.setLatLng([nearest.latitude, nearest.longitude]);
      item.marker.setStyle({ opacity: 1, fillOpacity: 0.95 });
    } else if (item.marker) {
      item.marker.setStyle({ opacity: 0, fillOpacity: 0 });
    }
  });
  (state.dashCharts || []).forEach((chart) => {
    if (!chart) return;
    if (time == null) {
      if (chart !== source) paintChart(chart, -1);
      return;
    }
    let best = -1;
    chart.points.forEach((point, index) => {
      const pointTime = new Date(point.t).getTime();
      if (best < 0 || Math.abs(pointTime - time) < Math.abs(new Date(chart.points[best].t).getTime() - time)) best = index;
    });
    const hoverX = best >= 0 ? chart.points[best].x : null;
    if (chart !== source) paintChart(chart, best, hoverX);
  });
}

function bindDashboardChartHover(chart, tipId) {
  const canvas = chart?.canvas;
  const tip = document.getElementById(tipId);
  if (!canvas || !tip) return;
  canvas.onmousemove = (event) => {
    const rect = canvas.getBoundingClientRect();
    const x = event.clientX - rect.left;
    const plot = chart.plot;
    if (x < plot.left || x > plot.left + plot.width) {
      tip.hidden = true;
      paintChart(chart, -1);
      highlightDashboardPlace(null, chart);
      return;
    }
    const hoverX = chart.xMin + ((x - plot.left) / plot.width) * chart.xSpan;
    let best = -1;
    if (chart.xy?.length) {
      best = 0;
      chart.xy.forEach((item, index) => {
        if (Math.abs(item.x - x) < Math.abs(chart.xy[best].x - x)) best = index;
      });
    }
    paintChart(chart, best, hoverX);
    tip.hidden = false;
    if (best < 0) {
      tip.hidden = true;
      return;
    }
    const point = chart.points[best];
    const place = locatePoint(point, chart.track || []);
    const coords = place.latitude == null ? "нет координат" : `${place.latitude.toFixed(5)}, ${place.longitude.toFixed(5)}`;
    const dist = place.dist == null ? "" : `<br>Путь: ${esc(chartTick(place.dist))} км`;
    tip.innerHTML = `<strong>${esc(chart.metric.title)}</strong><br>Время: ${esc(chartTime(point.t))}<br>Значение: ${esc(chartTick(Number(point.v)))} ${esc(chart.metric.unit)}<br>${esc(coords)}${dist}`;
    const left = Math.min(Math.max(chart.xy[best].x + 12, 8), rect.width - 200);
    const top = Math.min(Math.max(chart.xy[best].y - 56, 8), rect.height - 92);
    tip.style.left = `${left}px`;
    tip.style.top = `${top}px`;
    highlightDashboardPlace(new Date(point.t).getTime(), chart);
  };
  canvas.onmouseleave = () => {
    tip.hidden = true;
    highlightDashboardPlace(null, null);
    (state.dashCharts || []).forEach((item) => paintChart(item, -1));
  };
}

function openCreateDashboard() {
  openDialog("Новый дашборд", `<label>Название<input name="name" required maxlength="80"></label>`, async (form) => {
    const created = await api("/api/organizations/" + orgId() + "/dashboards", {
      method: "POST",
      body: JSON.stringify({ name: field(form, "name") }),
    });
    state.dashId = created.id;
  });
}

function openAddChart() {
  const vehicles = state.lists.vehicle || [];
  const selected = vehicles[0];
  const metrics = selected?.metrics?.length ? selected.metrics : state.metrics;
  openDialog("График на дашборде", `
    <label>Автомобиль<select name="vehicleId" id="dash-chart-vehicle">${dashboardVehicleOptions(vehicles, selected?.id)}</select></label>
    <label>Показание<select name="metric" id="dash-chart-metric">${metricOptions(metrics[0]?.key, metrics)}</select></label>
    <label>Ось X<select name="xAxis">
      <option value="time">Время</option>
      <option value="distance">Расстояние</option>
    </select></label>
  `, async (form) => {
    const widgets = currentDashboardWidgets();
    widgets.push({
      type: "chart",
      vehicleId: Number(field(form, "vehicleId")),
      metric: field(form, "metric"),
      xAxis: field(form, "xAxis") || "time",
    });
    await persistDashboardWidgets(widgets);
  });
  const vehicleSelect = document.getElementById("dash-chart-vehicle");
  const metricSelect = document.getElementById("dash-chart-metric");
  vehicleSelect?.addEventListener("change", () => {
    const vehicle = vehicles.find((item) => String(item.id) === String(vehicleSelect.value));
    const next = vehicle?.metrics?.length ? vehicle.metrics : state.metrics;
    metricSelect.innerHTML = metricOptions(next[0]?.key, next);
  });
}

function openAddMap() {
  const vehicles = state.lists.vehicle || [];
  openDialog("Карта на дашборде", `
    <label>Автомобиль<select name="vehicleId">${dashboardVehicleOptions(vehicles, vehicles[0]?.id)}</select></label>
  `, async (form) => {
    const widgets = currentDashboardWidgets();
    widgets.push({
      type: "map",
      vehicleId: Number(field(form, "vehicleId")),
    });
    await persistDashboardWidgets(widgets);
  });
}

function fillDashboardPdfPage(pdf, pageWidth, pageHeight) {
  pdf.setFillColor(12, 49, 86);
  pdf.rect(0, 0, pageWidth, pageHeight, "F");
}

function relayoutDashboardCharts(cssHeight) {
  state.dashCharts = (state.dashCharts || []).map((chart) => {
    if (!chart?.canvas || !chart.widget) return chart;
    const next = prepareChart(
      chart.canvas,
      chart.data || { metric: chart.metric, from: chart.xMin, to: chart.xMin + chart.xSpan, off: chart.off || [] },
      chart.rawPoints || chart.points || [],
      chart.xMode,
      chart.track || [],
      cssHeight,
    );
    next.widget = chart.widget;
    next.track = chart.track;
    next.data = chart.data;
    next.rawPoints = chart.rawPoints;
    paintChart(next, -1);
    bindDashboardChartHover(next, "dash-tip-" + chart.widget.id);
    return next;
  });
}

function waitForImages(root, timeout = 4000) {
  const images = [...(root?.querySelectorAll("img") || [])];
  return Promise.all(images.map((img) => {
    if (img.complete && img.naturalWidth) return Promise.resolve();
    return new Promise((resolve) => {
      const done = () => resolve();
      img.addEventListener("load", done, { once: true });
      img.addEventListener("error", done, { once: true });
      setTimeout(done, timeout);
    });
  }));
}

async function bakeDashboardMapTiles(root) {
  const tiles = [...(root?.querySelectorAll(".leaflet-tile") || [])];
  const restores = [];
  const filter = "grayscale(1) invert(1) sepia(1) hue-rotate(175deg) saturate(4.2) brightness(0.58) contrast(1.15)";
  for (const img of tiles) {
    if (!img.complete || !img.naturalWidth) continue;
    try {
      const canvas = document.createElement("canvas");
      canvas.width = img.naturalWidth;
      canvas.height = img.naturalHeight;
      const ctx = canvas.getContext("2d");
      ctx.filter = filter;
      ctx.drawImage(img, 0, 0);
      restores.push({ img, src: img.getAttribute("src"), filter: img.style.filter });
      img.style.filter = "none";
      img.src = canvas.toDataURL("image/png");
    } catch (error) {
      // Cross-origin tiles stay as-is if the canvas cannot read them.
    }
  }
  await waitForImages(root);
  return () => {
    restores.forEach((item) => {
      item.img.style.filter = item.filter;
      if (item.src != null) item.img.src = item.src;
    });
  };
}

async function captureDashboardNode(node) {
  return html2canvas(node, {
    backgroundColor: "#0C3156",
    scale: 2,
    useCORS: true,
    logging: false,
    scrollX: 0,
    scrollY: -window.scrollY,
  });
}

function pdfImageSize(canvas, maxWidth, maxHeight) {
  let width = maxWidth;
  let height = (canvas.height * width) / canvas.width;
  if (height > maxHeight) {
    height = maxHeight;
    width = (canvas.width * height) / canvas.height;
  }
  return { width, height };
}

function drawPdfCanvas(pdf, canvas, x, y, width, height) {
  pdf.addImage(canvas.toDataURL("image/jpeg", 0.92), "JPEG", x, y, width, height);
}

function dashboardPreviewColumns(count) {
  if (count <= 1) return 1;
  if (count <= 8) return 2;
  if (count <= 15) return 3;
  return 4;
}

function drawDashboardPdfPreview(pdf, headerCanvas, chartCanvases, pageWidth, pageHeight, margin) {
  fillDashboardPdfPage(pdf, pageWidth, pageHeight);
  const usableWidth = pageWidth - margin * 2;
  let y = margin;
  if (headerCanvas) {
    const header = pdfImageSize(headerCanvas, usableWidth, 88);
    drawPdfCanvas(pdf, headerCanvas, margin + (usableWidth - header.width) / 2, y, header.width, header.height);
    y += header.height + 10;
  }
  const count = chartCanvases.length;
  if (!count) return;
  const cols = dashboardPreviewColumns(count);
  const rows = Math.ceil(count / cols);
    const gap = 7;
  const gridHeight = pageHeight - margin - y;
  const cellWidth = (usableWidth - gap * (cols - 1)) / cols;
  const cellHeight = (gridHeight - gap * (rows - 1)) / rows;
  chartCanvases.forEach((canvas, index) => {
    const col = index % cols;
    const row = Math.floor(index / cols);
    const size = pdfImageSize(canvas, cellWidth, cellHeight);
    const x = margin + col * (cellWidth + gap) + (cellWidth - size.width) / 2;
    const top = y + row * (cellHeight + gap) + (cellHeight - size.height) / 2;
    drawPdfCanvas(pdf, canvas, x, top, size.width, size.height);
  });
}

async function captureDashboardBlocks(blocks) {
  const canvases = [];
  for (const block of blocks) {
    block.scrollIntoView({ block: "center" });
    await waitForPaint();
    canvases.push(await captureDashboardNode(block));
  }
  return canvases;
}

async function downloadDashboardPdf() {
  const board = document.getElementById("dashboard-board");
  if (!board) return;
  if (typeof html2canvas !== "function" || !window.jspdf?.jsPDF) {
    throw new Error("Не удалось подготовить PDF");
  }
  const button = document.getElementById("dash-pdf");
  const previousLabel = button?.textContent;
  if (button) {
    button.disabled = true;
    button.textContent = "Готовлю PDF";
  }
  const notes = [...board.querySelectorAll(".dash-widget .muted")].map((node) => ({
    node,
    text: node.textContent,
  }));
  notes.forEach((item) => {
    item.node.textContent = dashboardPdfNote(item.text);
  });
  board.classList.add("dash-pdf-export");
  let restoreTiles = () => {};
  try {
    await waitForPaint();
    relayoutDashboardCharts(220);
    (state.dashMaps || []).forEach((item) => item.map?.invalidateSize());
    await waitForPaint();
    const pdf = new window.jspdf.jsPDF({ orientation: "landscape", unit: "pt", format: "a4" });
    const pageWidth = pdf.internal.pageSize.getWidth();
    const pageHeight = pdf.internal.pageSize.getHeight();
    const margin = 26;
    const gap = 12;
    const usableWidth = pageWidth - margin * 2;
    const usableHeight = pageHeight - margin * 2;
    const headerNode = board.querySelector(".dash-pdf-header");
    const widgets = [...board.querySelectorAll(".dash-widget")];
    const chartWidgets = widgets.filter((widget) => widget.querySelector("canvas.chart"));
    if (!headerNode && !widgets.length) throw new Error("Нечего сохранять в PDF");

    let pageOpen = false;
    if (chartWidgets.length) {
      board.classList.add("dash-pdf-preview");
      relayoutDashboardCharts(280);
      await waitForPaint();
      const headerCanvas = headerNode ? (await captureDashboardBlocks([headerNode]))[0] : null;
      const chartCanvases = await captureDashboardBlocks(chartWidgets);
      drawDashboardPdfPreview(pdf, headerCanvas, chartCanvases, pageWidth, pageHeight, margin);
      pageOpen = true;
      board.classList.remove("dash-pdf-preview");
    }

    relayoutDashboardCharts(220);
    await waitForPaint();
    (state.dashMaps || []).forEach((item) => item.map?.invalidateSize());
    await waitForPaint();
    await waitForImages(board);
    restoreTiles = await bakeDashboardMapTiles(board);

    let y = margin;
    const openPage = () => {
      if (pageOpen) pdf.addPage();
      fillDashboardPdfPage(pdf, pageWidth, pageHeight);
      y = margin;
      pageOpen = true;
    };
    if (!pageOpen) openPage();
    else {
      pdf.addPage();
      fillDashboardPdfPage(pdf, pageWidth, pageHeight);
      y = margin;
    }
    const detailBlocks = pageOpen && chartWidgets.length
      ? widgets
      : [headerNode, ...widgets].filter(Boolean);
    if (!detailBlocks.length) throw new Error("Нечего сохранять в PDF");
    for (const block of detailBlocks) {
      block.scrollIntoView({ block: "center" });
      await waitForPaint();
      const canvas = await captureDashboardNode(block);
      const size = pdfImageSize(canvas, usableWidth, usableHeight);
      if (y > margin && y + size.height > pageHeight - margin) openPage();
      const x = margin + (usableWidth - size.width) / 2;
      drawPdfCanvas(pdf, canvas, x, y, size.width, size.height);
      y += size.height + gap;
    }
    const name = (state.dashBoard?.name || "dashboard").replace(/[\\/:*?"<>|]+/g, "_");
    pdf.save(`${name}.pdf`);
  } finally {
    restoreTiles();
    board.classList.remove("dash-pdf-preview");
    board.classList.remove("dash-pdf-export");
    relayoutDashboardCharts(360);
    (state.dashMaps || []).forEach((item) => item.map?.invalidateSize());
    notes.forEach((item) => {
      item.node.textContent = item.text;
    });
    if (button) {
      button.disabled = false;
      button.textContent = previousLabel || "Скачать в PDF";
    }
    window.scrollTo(0, 0);
  }
}

document.getElementById("view").addEventListener("submit", async (event) => {
  const form = event.target;
  if (form.id !== "dash-period") return;
  event.preventDefault();
  state.dashFrom = form.from.value;
  state.dashTo = form.to.value;
  await render();
});

document.getElementById("view").addEventListener("click", async (event) => {
  if (state.panel !== "dashboards") return;
  try {
    if (event.target.closest("#create-dashboard")) {
      openCreateDashboard();
      return;
    }
    if (event.target.closest("#dash-back")) {
      state.dashId = null;
      state.dashBoard = null;
      await render();
      return;
    }
    if (event.target.closest("#dash-add-chart")) {
      openAddChart();
      return;
    }
    if (event.target.closest("#dash-add-map")) {
      openAddMap();
      return;
    }
    if (event.target.closest("#dash-pdf")) {
      await downloadDashboardPdf();
      return;
    }
    const open = event.target.closest("[data-open-dash]");
    if (open) {
      state.dashId = Number(open.dataset.openDash);
      await render();
      return;
    }
    const removeBoard = event.target.closest("[data-delete-dash]");
    if (removeBoard) {
      if (!confirm("Удалить дашборд?")) return;
      await api("/api/dashboards/" + removeBoard.dataset.deleteDash, { method: "DELETE" });
      if (String(state.dashId) === String(removeBoard.dataset.deleteDash)) {
        state.dashId = null;
        state.dashBoard = null;
      }
      await render();
      return;
    }
    const removeWidget = event.target.closest("[data-remove-widget]");
    if (removeWidget) {
      const widgets = currentDashboardWidgets().filter((widget) => widget.id !== removeWidget.dataset.removeWidget);
      await persistDashboardWidgets(widgets);
      await render();
    }
  } catch (error) {
    showError(error);
  }
});
