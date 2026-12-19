const state = { panel: "orgs", orgId: null, me: null, orgs: [], lists: {}, metrics: [] };

function esc(value) {
  return String(value ?? "").replace(/[&<>"']/g, (ch) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
  }[ch]));
}

function when(value) {
  if (!value) return "—";
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString("ru-RU");
}

function localInput(value) {
  const date = value ? new Date(value) : new Date();
  if (Number.isNaN(date.getTime())) return "";
  const pad = (n) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

function isoFromLocal(value) {
  if (!value) return "";
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? "" : date.toISOString();
}

async function api(path, options = {}) {
  const response = await fetch(path, {
    credentials: "same-origin",
    headers: { "Content-Type": "application/json", ...(options.headers || {}) },
    ...options,
  });
  if (response.status === 401) {
    location.href = "/login.html";
    throw new Error("Нужно войти");
  }
  const text = await response.text();
  const body = text ? JSON.parse(text) : {};
  if (!response.ok) throw new Error(body.error || "Ошибка запроса");
  return body;
}

function showError(error) {
  const node = document.getElementById("error");
  node.className = error ? "error" : "";
  node.textContent = error ? error.message || String(error) : "";
}

function orgId() {
  return Number(document.getElementById("org").value || state.orgId || 0);
}

function currentOrg() {
  return state.orgs.find((org) => org.id === orgId()) || null;
}

function field(form, name) {
  return String(new FormData(form).get(name) || "").trim();
}

async function loadOrgs() {
  state.orgs = await api("/api/organizations");
  const select = document.getElementById("org");
  const previous = select.value;
  select.innerHTML = state.orgs.map((org) =>
    `<option value="${org.id}">${esc(org.name)}</option>`).join("");
  if (previous) select.value = previous;
  state.orgId = orgId() || null;
}

function table(headers, rows) {
  return `<table><thead><tr>${headers.map((item) => `<th>${item}</th>`).join("")}</tr></thead><tbody>
    ${rows.join("") || `<tr><td colspan="${headers.length}" class="muted">Пока пусто</td></tr>`}
  </tbody></table>`;
}

function rowActions(kind, id, extra = "") {
  return `<td class="actions-cell">
    ${extra}
    <button type="button" class="ghost" data-edit="${kind}" data-id="${id}">Редактировать</button>
    <button type="button" class="danger" data-delete="${kind}" data-id="${id}">Удалить</button>
  </td>`;
}

function metricOptions(selected) {
  return state.metrics.map((item) =>
    `<option value="${item.key}"${item.key === selected ? " selected" : ""}>${esc(item.title)}, ${esc(item.unit)}</option>`).join("");
}

function obdMark(vehicle) {
  const ok = vehicle.obdAvailable;
  return `<span class="dot ${ok ? "ok" : "bad"}"></span>${ok ? "OBD на связи" : "OBD нет"}`;
}

function coords(vehicle) {
  if (vehicle.latitude == null || vehicle.longitude == null) return "нет координат";
  return `${Number(vehicle.latitude).toFixed(5)}, ${Number(vehicle.longitude).toFixed(5)}`;
}

async function render() {
  showError(null);
  const view = document.getElementById("view");
  try {
    view.innerHTML = await panels[state.panel]();
    if (state.panel === "charts") await drawChart();
    if (state.panel === "map") drawMap();
  } catch (error) {
    showError(error);
  }
}

const panels = {
  async orgs() {
    const rows = state.orgs.map((org) => `<tr>
      <td>${esc(org.name)}</td>
      <td>${esc(org.ownerLogin || org.ownerName || "—")}</td>
      <td>${(org.admins || []).map((admin) => esc(admin.login || admin.displayName)).join(", ") || "—"}</td>
      ${rowActions("org", org.id, org.owned ? `<button type="button" class="ghost" data-admins="${org.id}">Администраторы</button>` : "")}
    </tr>`);
    return `<h1>Организации</h1>
      <p class="muted">Организацию создаёт администратор и становится её владельцем. Владелец один: он добавляет администраторов по логину и может передать владение.</p>
      <form class="form cols" data-action="create-org">
        <label>Название<input name="name" required></label>
        <label>&nbsp;<button type="submit">Создать</button></label>
      </form>
      ${table(["Название", "Владелец", "Администраторы", ""], rows)}`;
  },
  async vehicles() {
    const id = orgId();
    const vehicles = id ? await api("/api/vehicles?organizationId=" + id) : [];
    state.lists.vehicle = vehicles;
    const rows = vehicles.map((vehicle) => `<tr>
      <td class="mono">${esc(vehicle.id)}</td>
      <td>${esc(vehicle.brand)}</td>
      <td>${esc(vehicle.plate)}</td>
      <td class="mono">${esc(vehicle.autoLogin)}</td>
      <td>${obdMark(vehicle)}<br><span class="muted">${when(vehicle.lastSeenAt)}</span><br><span class="muted">${coords(vehicle)}</span></td>
      ${rowActions("vehicle", vehicle.id, `<button type="button" class="ghost" data-open="${vehicle.id}">График</button>
        <button type="button" class="ghost" data-track="${vehicle.id}">Маршрут</button>
        <button type="button" class="ghost" data-rules="${vehicle.id}">Алерты</button>`)}
    </tr>`);
    return `<h1>Автомобили</h1>
      <p class="muted">Числовой id нужен при настройке Android. autoLogin тоже можно ввести в телефоне — id подтянется с сервера. Один автомобиль принадлежит только этой организации.</p>
      <form class="form cols" data-action="create-vehicle">
        <label>Марка<input name="brand" required></label>
        <label>Госномер<input name="plate" required></label>
        <label>autoLogin<input name="autoLogin" required></label>
        <label>&nbsp;<button type="submit">Добавить автомобиль</button></label>
      </form>
      ${table(["id", "Марка", "Госномер", "autoLogin", "Связь", ""], rows)}`;
  },
  async map() {
    const id = orgId();
    const vehicles = id ? await api("/api/vehicles?organizationId=" + id) : [];
    state.lists.vehicle = vehicles;
    const selected = state.trackVehicle || vehicles[0]?.id || "";
    const from = state.trackFrom || localInput(Date.now() - 6 * 3600 * 1000);
    const to = state.trackTo || localInput(Date.now());
    const options = vehicles.map((vehicle) =>
      `<option value="${vehicle.id}"${String(vehicle.id) === String(selected) ? " selected" : ""}>${esc(vehicle.plate)} · ${esc(vehicle.brand)}</option>`).join("");
    const located = vehicles.filter((vehicle) => vehicle.latitude != null && vehicle.longitude != null);
    const rows = vehicles.map((vehicle) => `<tr>
      <td>${esc(vehicle.plate)}</td>
      <td>${esc(vehicle.brand)}</td>
      <td>${obdMark(vehicle)}</td>
      <td>${coords(vehicle)}</td>
      <td>${when(vehicle.lastSeenAt)}</td>
      <td><button type="button" class="ghost" data-track="${vehicle.id}">Маршрут</button></td>
    </tr>`);
    let trackNote = located.length ? `На карте ${located.length} из ${vehicles.length}` : "Пока нет координат";
    state.trackPoints = [];
    if (state.trackVehicle && selected) {
      const data = await api(`/api/vehicles/${selected}/track?from=${encodeURIComponent(isoFromLocal(from))}&to=${encodeURIComponent(isoFromLocal(to))}`);
      state.trackPoints = data.points || [];
      const car = vehicles.find((vehicle) => String(vehicle.id) === String(selected));
      trackNote = state.trackPoints.length
        ? `Маршрут ${car ? car.plate : ""}: ${state.trackPoints.length} точек`
        : "За период нет точек маршрута";
    }
    return `<h1>Карта</h1>
      <p class="muted">Последняя геопозиция автомобилей организации и маршрут выбранной машины за период. Координаты приходят с GPS телефона.</p>
      <form class="form cols" id="track-form">
        <label>Автомобиль<select name="vehicleId">${options}</select></label>
        <label>С<input name="from" type="datetime-local" value="${esc(from)}"></label>
        <label>По<input name="to" type="datetime-local" value="${esc(to)}"></label>
        <button type="submit">Показать маршрут</button>
        <button type="button" class="ghost" id="map-live">Все автомобили</button>
      </form>
      <p><button type="button" class="ghost" id="map-refresh">Обновить</button></p>
      <div id="map" class="map"></div>
      <p class="muted" id="map-note">${trackNote}</p>
      ${table(["Госномер", "Марка", "Связь", "Координаты", "Последний сигнал", ""], rows)}`;
  },
  async charts() {
    const id = orgId();
    const vehicles = id ? await api("/api/vehicles?organizationId=" + id) : [];
    state.lists.vehicle = vehicles;
    const selected = state.chartVehicle || vehicles[0]?.id || "";
    const metric = state.chartMetric || "speed";
    const from = state.chartFrom || localInput(Date.now() - 6 * 3600 * 1000);
    const to = state.chartTo || localInput(Date.now());
    const options = vehicles.map((vehicle) =>
      `<option value="${vehicle.id}"${String(vehicle.id) === String(selected) ? " selected" : ""}>${esc(vehicle.plate)} · ${esc(vehicle.brand)}</option>`).join("");
    const latest = selected ? await api("/api/vehicles/" + selected + "/latest") : { sample: null, vehicle: null };
    const sample = latest.sample || {};
    const live = state.metrics.map((item) => `<div class="panel"><span class="muted">${esc(item.title)}</span>
      <strong>${sample[item.key] == null ? "—" : esc(sample[item.key])}</strong>
      <span class="muted">${esc(item.unit)}</span></div>`).join("");
    return `<h1>Графики</h1>
      <form class="form cols" id="chart-form">
        <label>Автомобиль<select name="vehicleId">${options}</select></label>
        <label>Показание<select name="metric">${metricOptions(metric)}</select></label>
        <label>С<input name="from" type="datetime-local" value="${esc(from)}"></label>
        <label>По<input name="to" type="datetime-local" value="${esc(to)}"></label>
        <button type="submit">Показать</button>
      </form>
      <div class="live">${live || "<p class='muted'>Нет текущих показаний</p>"}</div>
      <div class="chart-wrap">
        <canvas id="chart" class="chart"></canvas>
        <div id="chart-tip" class="chart-tip" hidden></div>
      </div>
      <div class="chart-stats" id="chart-stats"></div>
      <p class="muted" id="chart-note"></p>`;
  },
  async alerts() {
    const id = orgId();
    const from = state.alertFrom || localInput(Date.now() - 24 * 3600 * 1000);
    const to = state.alertTo || localInput(Date.now());
    const data = id ? await api(`/api/alerts?organizationId=${id}&from=${encodeURIComponent(isoFromLocal(from))}&to=${encodeURIComponent(isoFromLocal(to))}`) : { vehicles: [], events: [] };
    const cars = (data.vehicles || []).map((item) => `<tr>
      <td class="mono">${esc(item.vehicle.id)}</td>
      <td>${esc(item.vehicle.plate)}</td>
      <td>${esc(item.vehicle.brand)}</td>
      <td>${esc(item.count)}</td>
      <td>${(item.metrics || []).map(esc).join(", ")}</td>
      <td>${when(item.lastAt)}</td>
    </tr>`);
    const events = (data.events || []).map((item) => `<tr>
      <td>${when(item.happenedAt)}</td>
      <td>${esc(item.plate)}</td>
      <td>${esc(item.title)}</td>
      <td>${esc(item.value)} ${esc(item.unit)}</td>
      <td>${esc(item.threshold)} ${esc(item.unit)}</td>
    </tr>`);
    return `<h1>Алерты</h1>
      <p class="muted">Автомобили, по которым за период сработал хотя бы один порог.</p>
      <form class="form cols" id="alert-form">
        <label>С<input name="from" type="datetime-local" value="${esc(from)}"></label>
        <label>По<input name="to" type="datetime-local" value="${esc(to)}"></label>
        <button type="submit">Показать</button>
      </form>
      ${table(["id", "Госномер", "Марка", "Срабатываний", "Показания", "Последний"], cars)}
      <h2>Журнал</h2>
      ${table(["Время", "Госномер", "Показание", "Значение", "Порог"], events)}`;
  },
};

function drawMap() {
  const node = document.getElementById("map");
  if (!node || typeof L === "undefined") return;
  if (state.map) {
    state.map.remove();
    state.map = null;
  }
  const map = L.map(node, { scrollWheelZoom: true });
  L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
    attribution: "&copy; OpenStreetMap",
    maxZoom: 19,
  }).addTo(map);
  const bounds = [];
  if (state.trackVehicle) {
    const points = (state.trackPoints || []).map((point) => [Number(point.latitude), Number(point.longitude)]);
    points.forEach((point) => bounds.push(point));
    if (points.length > 1) {
      L.polyline(points, { color: "#3eb6ff", weight: 4 }).addTo(map);
    }
    if (points.length) {
      const first = state.trackPoints[0];
      const last = state.trackPoints[state.trackPoints.length - 1];
      L.circleMarker(points[0], { radius: 8, color: "#6ddeaf", fillColor: "#6ddeaf", fillOpacity: 0.9 })
        .addTo(map)
        .bindPopup(`Старт<br>${when(first.t)}`);
      L.circleMarker(points[points.length - 1], { radius: 8, color: "#ff7b7b", fillColor: "#ff7b7b", fillOpacity: 0.9 })
        .addTo(map)
        .bindPopup(`Финиш<br>${when(last.t)}${last.speed == null ? "" : `<br>${esc(last.speed)} км/ч`}`);
    }
  } else {
    const vehicles = (state.lists.vehicle || []).filter((vehicle) => vehicle.latitude != null && vehicle.longitude != null);
    vehicles.forEach((vehicle) => {
      const point = [Number(vehicle.latitude), Number(vehicle.longitude)];
      bounds.push(point);
      L.marker(point).addTo(map).bindPopup(
        `<strong>${esc(vehicle.plate)}</strong><br>${esc(vehicle.brand)}<br>${obdMark(vehicle)}<br>${when(vehicle.lastSeenAt)}`,
      );
    });
  }
  if (bounds.length === 1) map.setView(bounds[0], 14);
  else if (bounds.length > 1) map.fitBounds(bounds, { padding: [28, 28] });
  else map.setView([55.75, 37.62], 10);
  state.map = map;
  setTimeout(() => map.invalidateSize(), 50);
}

function chartTick(value) {
  const abs = Math.abs(value);
  if (abs >= 100) return value.toFixed(0);
  if (abs >= 10) return value.toFixed(1);
  return value.toFixed(2);
}

function chartTime(value, compact = false) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return String(value);
  if (compact) return date.toLocaleString("ru-RU", { hour: "2-digit", minute: "2-digit" });
  return date.toLocaleString("ru-RU", { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit" });
}

function niceTicks(min, max, count) {
  const span = max - min || 1;
  const raw = span / count;
  const mag = 10 ** Math.floor(Math.log10(raw));
  const norm = raw / mag;
  const step = (norm < 1.5 ? 1 : norm < 3 ? 2 : norm < 7 ? 5 : 10) * mag;
  const start = Math.floor(min / step) * step;
  const ticks = [];
  for (let value = start; value <= max + step * 0.01; value += step) ticks.push(Number(value.toFixed(6)));
  return ticks;
}

function chartOffAt(chart, time) {
  return (chart.off || []).find((gap) => {
    const from = new Date(gap.from).getTime();
    const to = new Date(gap.to).getTime();
    return time >= from && time <= to;
  }) || null;
}

function paintChart(hoverIndex = -1, hoverTime = null) {
  const chart = state.chart;
  if (!chart) return;
  const { canvas, ctx, width, height, dpr, points, metric, plot } = chart;
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, width, height);
  ctx.fillStyle = "#0c1015";
  ctx.fillRect(0, 0, width, height);
  const xAt = (time) => plot.left + ((time - chart.tMin) / chart.tSpan) * plot.width;
  (chart.off || []).forEach((gap) => {
    const left = Math.max(plot.left, xAt(new Date(gap.from).getTime()));
    const right = Math.min(plot.left + plot.width, xAt(new Date(gap.to).getTime()));
    if (right <= left) return;
    ctx.fillStyle = "rgba(255, 123, 123, 0.24)";
    ctx.fillRect(left, plot.top, right - left, plot.height);
  });
  ctx.strokeStyle = "#2a3848";
  ctx.lineWidth = 1;
  ctx.strokeRect(plot.left, plot.top, plot.width, plot.height);
  ctx.font = "12px Segoe UI, sans-serif";
  ctx.fillStyle = "#8e9bab";
  ctx.textAlign = "right";
  ctx.textBaseline = "middle";
  chart.yTicks.forEach((tick) => {
    const y = plot.top + (1 - (tick - chart.yMin) / chart.ySpan) * plot.height;
    ctx.strokeStyle = "#223040";
    ctx.beginPath();
    ctx.moveTo(plot.left, y);
    ctx.lineTo(plot.left + plot.width, y);
    ctx.stroke();
    ctx.fillStyle = "#8e9bab";
    ctx.fillText(chartTick(tick), plot.left - 8, y);
  });
  ctx.textAlign = "center";
  ctx.textBaseline = "top";
  chart.xTicks.forEach((tick) => {
    const x = plot.left + ((tick - chart.tMin) / chart.tSpan) * plot.width;
    ctx.strokeStyle = "#223040";
    ctx.beginPath();
    ctx.moveTo(x, plot.top);
    ctx.lineTo(x, plot.top + plot.height);
    ctx.stroke();
    ctx.fillStyle = "#8e9bab";
    ctx.fillText(chartTime(tick, chart.width < 520).replace(",", ""), x, plot.top + plot.height + 8);
  });
  ctx.save();
  ctx.translate(14, plot.top + plot.height / 2);
  ctx.rotate(-Math.PI / 2);
  ctx.fillStyle = "#8fd6ff";
  ctx.textAlign = "center";
  ctx.fillText(`${metric.title}, ${metric.unit}`, 0, 0);
  ctx.restore();
  const xy = points.map((point) => ({
    x: xAt(new Date(point.t).getTime()),
    y: plot.top + (1 - (Number(point.v) - chart.yMin) / chart.ySpan) * plot.height,
    point,
    t: new Date(point.t).getTime(),
  }));
  const broken = (left, right) => (chart.off || []).some((gap) => {
    const from = new Date(gap.from).getTime();
    const to = new Date(gap.to).getTime();
    return from < right.t && to > left.t;
  });
  const segments = [];
  let current = [];
  xy.forEach((item, index) => {
    if (index && broken(xy[index - 1], item)) {
      if (current.length) segments.push(current);
      current = [];
    }
    current.push(item);
  });
  if (current.length) segments.push(current);
  segments.forEach((segment) => {
    if (segment.length > 1) {
      const fill = ctx.createLinearGradient(0, plot.top, 0, plot.top + plot.height);
      fill.addColorStop(0, "rgba(62, 182, 255, 0.28)");
      fill.addColorStop(1, "rgba(62, 182, 255, 0.02)");
      ctx.beginPath();
      segment.forEach((item, index) => index ? ctx.lineTo(item.x, item.y) : ctx.moveTo(item.x, item.y));
      ctx.lineTo(segment[segment.length - 1].x, plot.top + plot.height);
      ctx.lineTo(segment[0].x, plot.top + plot.height);
      ctx.closePath();
      ctx.fillStyle = fill;
      ctx.fill();
    }
    ctx.strokeStyle = "#3eb6ff";
    ctx.lineWidth = 2;
    ctx.beginPath();
    segment.forEach((item, index) => index ? ctx.lineTo(item.x, item.y) : ctx.moveTo(item.x, item.y));
    ctx.stroke();
    if (segment.length === 1) {
      ctx.fillStyle = "#3eb6ff";
      ctx.beginPath();
      ctx.arc(segment[0].x, segment[0].y, 5, 0, Math.PI * 2);
      ctx.fill();
    }
  });
  if (hoverTime != null) {
    const x = xAt(hoverTime);
    ctx.strokeStyle = chartOffAt(chart, hoverTime) ? "#ff7b7b" : "#8fd6ff";
    ctx.setLineDash([4, 4]);
    ctx.beginPath();
    ctx.moveTo(x, plot.top);
    ctx.lineTo(x, plot.top + plot.height);
    ctx.stroke();
    ctx.setLineDash([]);
  }
  if (hoverIndex >= 0 && xy[hoverIndex] && hoverTime != null && !chartOffAt(chart, hoverTime)) {
    const item = xy[hoverIndex];
    ctx.fillStyle = "#e7eef5";
    ctx.beginPath();
    ctx.arc(item.x, item.y, 4.5, 0, Math.PI * 2);
    ctx.fill();
    ctx.strokeStyle = "#3eb6ff";
    ctx.stroke();
  }
  chart.xy = xy;
}

function bindChartHover() {
  const canvas = document.getElementById("chart");
  const tip = document.getElementById("chart-tip");
  if (!canvas || !tip) return;
  canvas.onmousemove = (event) => {
    const chart = state.chart;
    if (!chart) return;
    const rect = canvas.getBoundingClientRect();
    const x = event.clientX - rect.left;
    const plot = chart.plot;
    if (x < plot.left || x > plot.left + plot.width) {
      tip.hidden = true;
      paintChart(-1);
      return;
    }
    const time = chart.tMin + ((x - plot.left) / plot.width) * chart.tSpan;
    const off = chartOffAt(chart, time);
    let best = -1;
    if (chart.xy?.length) {
      best = 0;
      chart.xy.forEach((item, index) => {
        if (Math.abs(item.x - x) < Math.abs(chart.xy[best].x - x)) best = index;
      });
    }
    paintChart(off ? -1 : best, time);
    tip.hidden = false;
    if (off) {
      tip.innerHTML = `<strong>Машина выключена</strong><br>Время: ${esc(chartTime(time))}<br>Показаний не было больше 3 минут`;
      tip.style.left = `${Math.min(Math.max(x + 12, 8), rect.width - 220)}px`;
      tip.style.top = "28px";
      return;
    }
    if (best < 0) {
      tip.hidden = true;
      return;
    }
    const point = chart.points[best];
    tip.innerHTML = `<strong>${esc(chart.metric.title)}</strong><br>Время: ${esc(chartTime(point.t))}<br>Значение: ${esc(chartTick(Number(point.v)))} ${esc(chart.metric.unit)}`;
    const left = Math.min(Math.max(chart.xy[best].x + 12, 8), rect.width - 180);
    const top = Math.min(Math.max(chart.xy[best].y - 48, 8), rect.height - 72);
    tip.style.left = `${left}px`;
    tip.style.top = `${top}px`;
  };
  canvas.onmouseleave = () => {
    tip.hidden = true;
    paintChart(-1);
  };
}

async function drawChart() {
  const canvas = document.getElementById("chart");
  if (!canvas) return;
  const form = document.getElementById("chart-form");
  const vehicleId = form.vehicleId.value;
  if (!vehicleId) return;
  const metricKey = form.metric.value;
  const from = isoFromLocal(form.from.value);
  const to = isoFromLocal(form.to.value);
  const data = await api(`/api/vehicles/${vehicleId}/series?metric=${encodeURIComponent(metricKey)}&from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`);
  const points = data.points || [];
  const rect = canvas.getBoundingClientRect();
  const dpr = window.devicePixelRatio || 1;
  const cssWidth = Math.max(320, Math.floor(rect.width));
  const cssHeight = 360;
  canvas.width = Math.floor(cssWidth * dpr);
  canvas.height = Math.floor(cssHeight * dpr);
  canvas.style.height = `${cssHeight}px`;
  const plot = { left: 64, top: 18, width: cssWidth - 84, height: cssHeight - 62 };
  const values = points.map((point) => Number(point.v));
  const times = points.map((point) => new Date(point.t).getTime()).filter((value) => !Number.isNaN(value));
  let yMin = values.length ? Math.min(...values) : 0;
  let yMax = values.length ? Math.max(...values) : 1;
  if (yMin === yMax) {
    yMin -= 1;
    yMax += 1;
  }
  const pad = (yMax - yMin) * 0.08;
  yMin -= pad;
  yMax += pad;
  let tMin = new Date(data.from).getTime();
  let tMax = new Date(data.to).getTime();
  if (Number.isNaN(tMin) || Number.isNaN(tMax) || tMin === tMax) {
    tMin = times.length ? Math.min(...times) : Date.now() - 3600_000;
    tMax = times.length ? Math.max(...times) : Date.now();
  }
  if (tMin === tMax) {
    tMin -= 60_000;
    tMax += 60_000;
  }
  const tSpan = Math.max(tMax - tMin, 1);
  const yTicks = niceTicks(yMin, yMax, 5);
  yMin = Math.min(yMin, yTicks[0]);
  yMax = Math.max(yMax, yTicks[yTicks.length - 1]);
  const xTicks = [];
  const xCount = cssWidth < 520 ? 3 : 6;
  for (let i = 0; i < xCount; i += 1) xTicks.push(tMin + (tSpan * i) / Math.max(xCount - 1, 1));
  state.chart = {
    canvas,
    ctx: canvas.getContext("2d"),
    width: cssWidth,
    height: cssHeight,
    dpr,
    points,
    off: data.off || [],
    metric: data.metric,
    plot,
    yMin,
    ySpan: yMax - yMin || 1,
    tMin,
    tSpan,
    yTicks,
    xTicks,
  };
  paintChart(-1);
  bindChartHover();
  const stats = document.getElementById("chart-stats");
  const note = document.getElementById("chart-note");
  if (!points.length) {
    stats.innerHTML = "";
    const offCount = (data.off || []).length;
    note.textContent = offCount
      ? "За период нет точек. Красным отмечено время, когда машина считалась выключенной: показаний не было больше 3 минут."
      : "За период нет точек";
    return;
  }
  const min = Math.min(...values);
  const max = Math.max(...values);
  const avg = values.reduce((sum, value) => sum + value, 0) / values.length;
  const last = values[values.length - 1];
  stats.innerHTML = [
    ["Минимум", min],
    ["Максимум", max],
    ["Среднее", avg],
    ["Последнее", last],
  ].map(([title, value]) => `<div class="panel"><span class="muted">${title}</span><strong>${esc(chartTick(value))}</strong><span class="muted">${esc(data.metric.unit)}</span></div>`).join("");
  const offCount = (data.off || []).length;
  note.textContent = `${data.metric.title}: ${points.length} точек с ${chartTime(points[0].t)} по ${chartTime(points[points.length - 1].t)}. Наведите курсор на график, чтобы увидеть время и значение.${offCount ? " Красным отмечены периоды, когда машина считалась выключенной: показаний не было больше 3 минут." : ""}`;
}

function openDialog(title, body, onSave) {
  const dialog = document.getElementById("dialog");
  document.getElementById("dialog-title").textContent = title;
  document.getElementById("dialog-body").innerHTML = body;
  document.getElementById("dialog-error").hidden = true;
  dialog.hidden = false;
  document.getElementById("dialog-form").onsubmit = async (event) => {
    event.preventDefault();
    try {
      await onSave(event.target);
      dialog.hidden = true;
      await loadOrgs();
      await render();
    } catch (error) {
      const box = document.getElementById("dialog-error");
      box.hidden = false;
      box.textContent = error.message;
    }
  };
}

document.getElementById("dialog-cancel").addEventListener("click", () => {
  document.getElementById("dialog").hidden = true;
});

document.querySelectorAll(".side nav button").forEach((button) => {
  button.addEventListener("click", () => {
    state.panel = button.dataset.panel;
    if (state.panel === "map") state.trackVehicle = null;
    document.querySelectorAll(".side nav button").forEach((item) => item.classList.toggle("active", item === button));
    render();
  });
});

document.getElementById("org").addEventListener("change", () => {
  state.orgId = orgId();
  render();
});

document.getElementById("logout").addEventListener("click", async () => {
  await api("/api/auth/logout", { method: "POST" });
  location.href = "/login.html";
});

document.getElementById("view").addEventListener("submit", async (event) => {
  const form = event.target;
  if (form.id === "chart-form") {
    event.preventDefault();
    state.chartVehicle = form.vehicleId.value;
    state.chartMetric = form.metric.value;
    state.chartFrom = form.from.value;
    state.chartTo = form.to.value;
    await render();
    return;
  }
  if (form.id === "track-form") {
    event.preventDefault();
    state.trackVehicle = form.vehicleId.value;
    state.trackFrom = form.from.value;
    state.trackTo = form.to.value;
    await render();
    return;
  }
  if (form.id === "alert-form") {
    event.preventDefault();
    state.alertFrom = form.from.value;
    state.alertTo = form.to.value;
    await render();
    return;
  }
  const action = form.dataset.action;
  if (!action) return;
  event.preventDefault();
  try {
    if (action === "create-org") {
      await api("/api/organizations", { method: "POST", body: JSON.stringify({ name: field(form, "name") }) });
    }
    if (action === "create-vehicle") {
      await api("/api/vehicles", {
        method: "POST",
        body: JSON.stringify({
          organizationId: orgId(),
          brand: field(form, "brand"),
          plate: field(form, "plate"),
          autoLogin: field(form, "autoLogin"),
        }),
      });
    }
    await loadOrgs();
    await render();
  } catch (error) {
    showError(error);
  }
});

document.getElementById("view").addEventListener("click", async (event) => {
  if (event.target.closest("#map-refresh")) {
    await render();
    return;
  }
  if (event.target.closest("#map-live")) {
    state.trackVehicle = null;
    await render();
    return;
  }
  const edit = event.target.closest("[data-edit]");
  const remove = event.target.closest("[data-delete]");
  const open = event.target.closest("[data-open]");
  const track = event.target.closest("[data-track]");
  const rules = event.target.closest("[data-rules]");
  const admins = event.target.closest("[data-admins]");
  try {
    if (open) {
      state.chartVehicle = open.dataset.open;
      state.panel = "charts";
      document.querySelectorAll(".side nav button").forEach((item) => item.classList.toggle("active", item.dataset.panel === "charts"));
      await render();
    }
    if (track) {
      state.trackVehicle = track.dataset.track;
      state.panel = "map";
      document.querySelectorAll(".side nav button").forEach((item) => item.classList.toggle("active", item.dataset.panel === "map"));
      await render();
    }
    if (rules) {
      const vehicleId = rules.dataset.rules;
      const list = await api("/api/vehicles/" + vehicleId + "/rules");
      state.lists.rule = list;
      const rows = list.map((rule) => `<tr>
        <td>${esc(rule.title)}</td>
        <td>${esc(rule.threshold)} ${esc(rule.unit)}</td>
        <td>${rule.enabled ? "включён" : "выключен"}</td>
        <td class="actions-cell"><button type="button" class="danger" data-delete-rule="${rule.id}">Удалить</button></td>
      </tr>`).join("");
      openDialog("Пороги автомобиля", `
        <label>Показание<select name="metric">${metricOptions("speed")}</select></label>
        <label>Порог<input name="threshold" type="number" step="0.1" required></label>
        <label class="check"><input name="enabled" type="checkbox" checked> Включён</label>
        <div class="scroll">${table(["Показание", "Порог", "Состояние", ""], [rows || `<tr><td colspan="4" class="muted">Пока пусто</td></tr>`])}</div>
      `, async (form) => {
        await api("/api/vehicles/" + vehicleId + "/rules", {
          method: "POST",
          body: JSON.stringify({
            metric: field(form, "metric"),
            threshold: field(form, "threshold"),
            enabled: form.enabled.checked,
          }),
        });
      });
    }
    if (admins) {
      const org = state.orgs.find((item) => String(item.id) === String(admins.dataset.admins));
      openDialog("Администраторы организации", `
        <p class="muted">Владелец: ${esc(org.ownerLogin || org.ownerName)}. Добавление и удаление доступны только владельцу.</p>
        <label>Логин администратора<input name="login" required></label>
        <label>Передать владение логину<input name="ownerLogin"></label>
        <div>${(org.admins || []).map((admin) => `<p>${esc(admin.login || admin.displayName)}
          ${admin.id === org.ownerId ? "" : `<button type="button" class="danger" data-remove-admin="${admin.id}" data-org="${org.id}">Удалить</button>`}</p>`).join("")}</div>
      `, async (form) => {
        const login = field(form, "login");
        if (login) {
          await api("/api/organizations/" + org.id + "/admins", { method: "POST", body: JSON.stringify({ login }) });
        }
        const ownerLogin = field(form, "ownerLogin");
        if (ownerLogin) {
          await api("/api/organizations/" + org.id + "/owner", { method: "POST", body: JSON.stringify({ login: ownerLogin }) });
        }
      });
    }
    if (edit) {
      const kind = edit.dataset.edit;
      const id = edit.dataset.id;
      if (kind === "org") {
        const org = state.orgs.find((item) => String(item.id) === String(id));
        openDialog("Организация", `<label>Название<input name="name" value="${esc(org.name)}" required></label>`, async (form) => {
          await api("/api/organizations/" + id, { method: "PUT", body: JSON.stringify({ name: field(form, "name") }) });
        });
      }
      if (kind === "vehicle") {
        const vehicle = (state.lists.vehicle || []).find((item) => String(item.id) === String(id));
        openDialog("Автомобиль", `
          <label>Марка<input name="brand" value="${esc(vehicle.brand)}" required></label>
          <label>Госномер<input name="plate" value="${esc(vehicle.plate)}" required></label>
          <label>autoLogin<input name="autoLogin" value="${esc(vehicle.autoLogin)}" required></label>
        `, async (form) => {
          await api("/api/vehicles/" + id, {
            method: "PUT",
            body: JSON.stringify({ brand: field(form, "brand"), plate: field(form, "plate"), autoLogin: field(form, "autoLogin") }),
          });
        });
      }
    }
    if (remove) {
      const kind = remove.dataset.delete;
      const id = remove.dataset.id;
      if (!confirm("Удалить запись?")) return;
      if (kind === "org") await api("/api/organizations/" + id, { method: "DELETE" });
      if (kind === "vehicle") await api("/api/vehicles/" + id, { method: "DELETE" });
      await loadOrgs();
      await render();
    }
  } catch (error) {
    showError(error);
  }
});

document.getElementById("dialog-body").addEventListener("click", async (event) => {
  const rule = event.target.closest("[data-delete-rule]");
  const admin = event.target.closest("[data-remove-admin]");
  try {
    if (rule) {
      await api("/api/rules/" + rule.dataset.deleteRule, { method: "DELETE" });
      document.getElementById("dialog").hidden = true;
      await render();
    }
    if (admin) {
      await api(`/api/organizations/${admin.dataset.org}/admins/${admin.dataset.removeAdmin}`, { method: "DELETE" });
      document.getElementById("dialog").hidden = true;
      await loadOrgs();
      await render();
    }
  } catch (error) {
    showError(error);
  }
});

(async function boot() {
  try {
    state.me = await api("/api/auth/me");
    document.getElementById("who").textContent = state.me.displayName + (state.me.login ? " · " + state.me.login : "");
    const cfg = await fetch("/api/public/config").then((response) => response.json());
    state.metrics = cfg.metrics || [];
    await loadOrgs();
    await render();
  } catch (error) {
    showError(error);
  }
})();
