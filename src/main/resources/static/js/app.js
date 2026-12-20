const state = { panel: "orgs", orgId: null, me: null, orgs: [], lists: {}, metrics: [], catalog: [], dashId: null, dashBoard: null, dashMaps: [], dashCharts: [], dashTracks: {} };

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

function metricOptions(selected, metrics = state.metrics) {
  return metrics.map((item) =>
    `<option value="${item.key}"${item.key === selected ? " selected" : ""}>${esc(item.title)}${item.unit ? ", " + esc(item.unit) : ""}</option>`).join("");
}

function vehicleTitle(vehicle) {
  return [vehicle.brand, vehicle.model].filter(Boolean).join(" ");
}

function makeOptions(selected) {
  return `<option value="">Выберите марку</option>` + state.catalog.map((item) =>
    `<option value="${esc(item.name)}"${item.name === selected ? " selected" : ""}>${esc(item.name)}</option>`).join("");
}

function modelKey(item) {
  return item.key || `${item.name}|${item.powertrain || ""}`;
}

function modelLabel(item) {
  return item.label || item.name;
}

function modelSelected(item, selected, models) {
  if (!selected) return false;
  if (selected === modelKey(item) || selected === modelLabel(item) || selected === item.name) {
    if (selected === item.name) return models.find((entry) => entry.name === item.name) === item;
    return true;
  }
  return false;
}

function modelOptions(brand, selected) {
  const make = state.catalog.find((item) => item.name === brand);
  const models = make?.models || [];
  return `<option value="">Выберите модель</option>` + models.map((item) =>
    `<option value="${esc(modelKey(item))}"${modelSelected(item, selected, models) ? " selected" : ""}>${esc(modelLabel(item))}</option>`).join("");
}

function paramChecks(parameters, selected) {
  const chosen = new Set(selected || parameters.filter((item) => item.defaultEnabled).map((item) => item.key));
  const groups = [];
  for (const item of parameters) {
    let group = groups.find((entry) => entry.title === item.groupTitle);
    if (!group) {
      group = { title: item.groupTitle, items: [] };
      groups.push(group);
    }
    group.items.push(item);
  }
  return groups.map((group) => `<div class="param-group">
    <p class="muted">${esc(group.title)}</p>
    <div class="param-grid">${group.items.map((item) => `
      <label class="check"><input type="checkbox" name="params" value="${esc(item.key)}"${chosen.has(item.key) ? " checked" : ""}> ${esc(item.title)}${item.unit ? ", " + esc(item.unit) : ""}</label>
    `).join("")}</div>
  </div>`).join("") || `<p class="muted">Сначала выберите марку и модель</p>`;
}

function selectedParams(form) {
  return [...form.querySelectorAll('input[name="params"]:checked')].map((item) => item.value);
}

async function fillVehicleParams(root, brand, model, selected) {
  const box = root.querySelector("[data-params]");
  if (!box) return;
  if (!brand || !model) {
    box.innerHTML = `<p class="muted">Сначала выберите марку и модель</p>`;
    return;
  }
  const parameters = await api(`/api/catalog/parameters?brand=${encodeURIComponent(brand)}&model=${encodeURIComponent(model)}`);
  box.innerHTML = paramChecks(parameters, selected);
}

function bindVehicleForm(root, vehicle) {
  if (!root) return;
  const brand = root.querySelector('[name="brand"]');
  const model = root.querySelector('[name="model"]');
  if (!brand || !model) return;
  const refreshModels = async (keepModel) => {
    const current = keepModel ? (vehicle?.modelKey || vehicle?.model || model.value) : "";
    model.innerHTML = modelOptions(brand.value, current);
    await fillVehicleParams(root, brand.value, model.value, keepModel ? vehicle?.params : null);
  };
  brand.addEventListener("change", () => refreshModels(false));
  model.addEventListener("change", () => fillVehicleParams(root, brand.value, model.value, null));
  refreshModels(true);
}

function vehicleForm(vehicle = {}) {
  return `
    <label>Марка<select name="brand" required>${makeOptions(vehicle.brand || "")}</select></label>
    <label>Модель<select name="model" required>${modelOptions(vehicle.brand || "", vehicle.modelKey || vehicle.model || "")}</select></label>
    <label>Госномер<input name="plate" value="${esc(vehicle.plate || "")}" required></label>
    <label>autoLogin<input name="autoLogin" value="${esc(vehicle.autoLogin || "")}" required></label>
    <div class="param-box" data-params><p class="muted">Сначала выберите марку и модель</p></div>`;
}

function obdMark(vehicle) {
  const ok = vehicle.obdAvailable;
  return `<span class="dot ${ok ? "ok" : "bad"}"></span>${ok ? "OBD на связи" : "OBD нет"}`;
}

function coords(vehicle) {
  if (vehicle.latitude == null || vehicle.longitude == null) return "нет координат";
  return `${Number(vehicle.latitude).toFixed(5)}, ${Number(vehicle.longitude).toFixed(5)}`;
}

function cadValue(value, digits = 1) {
  if (value == null || value === "") return "—";
  const number = Number(value);
  return Number.isNaN(number) ? String(value) : number.toFixed(digits);
}

function cadSchematic(sample, vehicle) {
  const plate = vehicle?.plate ? esc(vehicle.plate) : "ТС";
  const coolant = cadValue(sample.coolantTemp, 0);
  const rpm = cadValue(sample.rpm, 0);
  const voltage = cadValue(sample.voltage, 1);
  const fuel = cadValue(sample.fuelLevel, 0);
  const speed = cadValue(sample.speed, 0);
  const lat = vehicle?.latitude == null ? "—" : Number(vehicle.latitude).toFixed(5);
  const lon = vehicle?.longitude == null ? "—" : Number(vehicle.longitude).toFixed(5);
  return `<div class="panel cad-panel">
    <svg viewBox="0 0 760 400" fill="none" role="img" aria-label="Чертёжная схема автомобиля ${plate}">
      <rect width="760" height="400" fill="transparent"/>
      <text x="24" y="28" fill="#76A9DA" font-family="JetBrains Mono, ui-monospace, monospace" font-size="11" letter-spacing="1.2">СХЕМА ${plate} // ПЕРЕДАЧА ТЕЛЕМЕТРИИ</text>
      <text x="736" y="28" text-anchor="end" fill="#76A9DA" font-family="JetBrains Mono, ui-monospace, monospace" font-size="11">GNSS ${lat}, ${lon}</text>
      <path d="M48 118 V292" stroke="#76A9DA" stroke-width="1"/>
      <path d="M42 118 H54 M42 292 H54" stroke="#76A9DA" stroke-width="1"/>
      <path d="M92 248 H148 L168 168 C176 142 198 128 236 124 H318 C352 124 372 138 386 164 L430 248 H508 C528 248 538 258 538 274 V292 H86 V268 C86 256 88 248 92 248 Z" stroke="#F0F7FF" stroke-width="1.9" fill="rgba(17,63,110,0.35)"/>
      <path d="M176 168 H300 C328 168 344 176 356 196 L372 228 H168 Z" stroke="#B8D8F8" stroke-width="1.3" fill="rgba(8,32,58,0.45)"/>
      <path d="M268 168 V228" stroke="#B8D8F8" stroke-width="1.1"/>
      <circle cx="168" cy="292" r="34" stroke="#F0F7FF" stroke-width="1.8"/>
      <circle cx="168" cy="292" r="18" stroke="#B8D8F8" stroke-width="1.2"/>
      <circle cx="448" cy="292" r="34" stroke="#F0F7FF" stroke-width="1.8"/>
      <circle cx="448" cy="292" r="18" stroke="#B8D8F8" stroke-width="1.2"/>
      <path d="M118 292 H218" stroke="#76A9DA" stroke-width="1" stroke-dasharray="10 4 2 4"/>
      <path d="M398 292 H498" stroke="#76A9DA" stroke-width="1" stroke-dasharray="10 4 2 4"/>
      <rect x="188" y="236" width="52" height="28" stroke="#F0F7FF" stroke-width="1.2"/>
      <text x="214" y="254" text-anchor="middle" fill="#B8D8F8" font-family="JetBrains Mono, ui-monospace, monospace" font-size="9">ДВС</text>
      <rect x="252" y="236" width="36" height="22" stroke="#F0F7FF" stroke-width="1.2"/>
      <text x="270" y="251" text-anchor="middle" fill="#B8D8F8" font-family="JetBrains Mono, ui-monospace, monospace" font-size="9">ECU</text>
      <rect x="300" y="238" width="28" height="20" stroke="#F0F7FF" stroke-width="1.2"/>
      <text x="314" y="252" text-anchor="middle" fill="#B8D8F8" font-family="JetBrains Mono, ui-monospace, monospace" font-size="8">АКБ</text>
      <rect x="392" y="236" width="46" height="24" stroke="#F0F7FF" stroke-width="1.2"/>
      <text x="415" y="252" text-anchor="middle" fill="#B8D8F8" font-family="JetBrains Mono, ui-monospace, monospace" font-size="8">БАК</text>
      <path d="M214 250 H415" stroke="#5CE1E6" stroke-width="1.3" stroke-dasharray="5 4"/>
      <path d="M292 124 V96" stroke="#F0F7FF" stroke-width="1.6"/>
      <circle cx="292" cy="92" r="3.2" fill="#5CE1E6"/>
      <path d="M276 100 A20 20 0 0 1 308 100" stroke="#38BDF8" stroke-width="1.3"/>
      <path d="M266 104 A32 32 0 0 1 318 104" stroke="#5CE1E6" stroke-width="1.2"/>
      <path d="M168 348 H448" stroke="#76A9DA" stroke-width="1"/>
      <path d="M168 342 V354 M448 342 V354" stroke="#76A9DA" stroke-width="1"/>
      <text x="308" y="366" text-anchor="middle" fill="#76A9DA" font-family="JetBrains Mono, ui-monospace, monospace" font-size="10">СКОРОСТЬ ${speed} км/ч</text>
      <path d="M214 236 V86 H118" stroke="#76A9DA" stroke-width="1"/>
      <path d="M118 86 H196" stroke="#F0F7FF" stroke-width="1.2"/>
      <text x="120" y="78" fill="#F0F7FF" font-family="JetBrains Mono, ui-monospace, monospace" font-size="10">ДВС ${coolant}°C</text>
      <text x="120" y="98" fill="#76A9DA" font-family="JetBrains Mono, ui-monospace, monospace" font-size="9">${rpm} об/мин</text>
      <path d="M314 238 V70 H248" stroke="#76A9DA" stroke-width="1"/>
      <path d="M220 70 H292" stroke="#F0F7FF" stroke-width="1.2"/>
      <text x="220" y="62" fill="#F0F7FF" font-family="JetBrains Mono, ui-monospace, monospace" font-size="10">АКБ ${voltage} В</text>
      <path d="M415 236 V318 H500" stroke="#76A9DA" stroke-width="1"/>
      <path d="M500 318 H586" stroke="#F0F7FF" stroke-width="1.2"/>
      <text x="502" y="310" fill="#F0F7FF" font-family="JetBrains Mono, ui-monospace, monospace" font-size="10">ТОПЛИВО ${fuel}%</text>
      <path d="M292 92 C 390 48, 500 52, 612 118" stroke="#5CE1E6" stroke-width="1.5" stroke-dasharray="7 6">
        <animate attributeName="stroke-dashoffset" from="0" to="-52" dur="1.4s" repeatCount="indefinite"/>
      </path>
      <text x="500" y="44" fill="#5CE1E6" font-family="JetBrains Mono, ui-monospace, monospace" font-size="10">MQTT / TLS</text>
      <path d="M612 248 L636 118 L660 248" stroke="#F0F7FF" stroke-width="1.6"/>
      <path d="M620 214 H652 M624 184 H648 M628 154 H644" stroke="#B8D8F8" stroke-width="1.2"/>
      <path d="M636 118 V96" stroke="#F0F7FF" stroke-width="1.5"/>
      <circle cx="636" cy="92" r="3" fill="#5CE1E6"/>
      <path d="M612 248 H660" stroke="#F0F7FF" stroke-width="1.4"/>
      <rect x="668" y="132" width="76" height="92" stroke="#5CE1E6" stroke-width="1.3" fill="rgba(7,28,52,0.76)"/>
      <text x="706" y="150" text-anchor="middle" fill="#5CE1E6" font-family="JetBrains Mono, ui-monospace, monospace" font-size="9">ЦОД ТЕЛЕМЕТРИИ</text>
      <text x="676" y="178" fill="#B8D8F8" font-family="JetBrains Mono, ui-monospace, monospace" font-size="8">${vehicle?.obdAvailable ? "OBD ONLINE" : "OBD OFF"}</text>
      <text x="676" y="198" fill="#34D399" font-family="JetBrains Mono, ui-monospace, monospace" font-size="8">КАНАЛ LTE</text>
    </svg>
  </div>`;
}

let renderSeq = 0;

async function render() {
  const seq = ++renderSeq;
  showError(null);
  const view = document.getElementById("view");
  try {
    if (state.chartMap) {
      state.chartMap.remove();
      state.chartMap = null;
    }
    if (typeof clearDashboardMaps === "function") clearDashboardMaps();
    const html = await panels[state.panel]();
    if (seq !== renderSeq) return;
    view.innerHTML = html;
    if (state.panel === "vehicles") bindVehicleForm(document.getElementById("create-vehicle"));
    if (state.panel === "charts") await drawChart();
    if (state.panel === "map") drawMap();
    if (state.panel === "dashboards" && typeof drawDashboard === "function") await drawDashboard();
  } catch (error) {
    if (seq !== renderSeq) return;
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
      <td>${esc(vehicleTitle(vehicle) || vehicle.brand)}</td>
      <td><span class="plate">${esc(vehicle.plate)}</span></td>
      <td class="mono">${esc(vehicle.autoLogin)}</td>
      <td>${obdMark(vehicle)}<br><span class="muted">${when(vehicle.lastSeenAt)}</span><br><span class="muted">${coords(vehicle)}</span></td>
      ${rowActions("vehicle", vehicle.id, `<button type="button" class="ghost" data-open="${vehicle.id}">График</button>
        <button type="button" class="ghost" data-track="${vehicle.id}">Маршрут</button>
        <button type="button" class="ghost" data-rules="${vehicle.id}">Алерты</button>`)}
    </tr>`);
    return `<h1>Автомобили</h1>
      <p class="muted">Числовой id нужен при настройке Android. autoLogin тоже можно ввести в телефоне — id подтянется с сервера. Один автомобиль принадлежит только этой организации.</p>
      <form class="form cols" data-action="create-vehicle" id="create-vehicle">
        ${vehicleForm()}
        <label>&nbsp;<button type="submit">Добавить автомобиль</button></label>
      </form>
      ${table(["id", "Марка и модель", "Госномер", "autoLogin", "Связь", ""], rows)}`;
  },
  async map() {
    const id = orgId();
    const vehicles = id ? await api("/api/vehicles?organizationId=" + id) : [];
    state.lists.vehicle = vehicles;
    const selected = state.trackVehicle || vehicles[0]?.id || "";
    const from = state.trackFrom || localInput(Date.now() - 6 * 3600 * 1000);
    const to = state.trackTo || localInput(Date.now());
    const options = vehicles.map((vehicle) =>
      `<option value="${vehicle.id}"${String(vehicle.id) === String(selected) ? " selected" : ""}>${esc(vehicle.plate)} · ${esc(vehicleTitle(vehicle) || vehicle.brand)}</option>`).join("");
    const located = vehicles.filter((vehicle) => vehicle.latitude != null && vehicle.longitude != null);
    const rows = vehicles.map((vehicle) => `<tr>
      <td><span class="plate">${esc(vehicle.plate)}</span></td>
      <td>${esc(vehicleTitle(vehicle) || vehicle.brand)}</td>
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
      `<option value="${vehicle.id}"${String(vehicle.id) === String(selected) ? " selected" : ""}>${esc(vehicle.plate)} · ${esc(vehicleTitle(vehicle) || vehicle.brand)}</option>`).join("");
    const latest = selected ? await api("/api/vehicles/" + selected + "/latest") : { sample: null, vehicle: null };
    const sample = latest.sample || {};
    const metrics = latest.vehicle?.metrics?.length ? latest.vehicle.metrics : state.metrics;
    state.chartMetrics = metrics;
    const live = metrics.map((item) => {
      const value = sample[item.key];
      const fuel = item.key === "fuelLevel" && value != null
        ? `<span class="fuel"><span style="width:${Math.max(0, Math.min(100, Number(value)))}%"></span></span>`
        : "";
      return `<div class="panel${item.key === metric ? " active" : ""}" data-metric="${esc(item.key)}"><span class="muted">${esc(item.title)}</span>
      <strong>${value == null ? "—" : esc(value)}</strong>
      <span class="muted">${esc(item.unit)}</span>${fuel}
      <canvas class="spark" data-spark="${esc(item.key)}"></canvas></div>`;
    }).join("");
    return `<h1>Графики</h1>
      <form class="form cols" id="chart-form">
        <label>Автомобиль<select name="vehicleId">${options}</select></label>
        <label>С<input name="from" type="datetime-local" value="${esc(from)}"></label>
        <label>По<input name="to" type="datetime-local" value="${esc(to)}"></label>
        <button type="submit">Показать</button>
      </form>
      <div class="live">${live || "<p class='muted'>Нет текущих показаний</p>"}</div>
      <div class="chart-toolbar">
        <label>Показание<select id="chart-metric">${metricOptions(metric, metrics)}</select></label>
      </div>
      <div class="chart-wrap">
        <canvas id="chart" class="chart"></canvas>
        <div id="chart-tip" class="chart-tip" hidden></div>
      </div>
      <div class="chart-wrap">
        <canvas id="chart-dist" class="chart"></canvas>
        <div id="chart-dist-tip" class="chart-tip" hidden></div>
      </div>
      <div id="chart-map" class="map chart-map"></div>
      <p class="muted chart-map-note" id="chart-map-note"></p>
      <div class="chart-stats" id="chart-stats"></div>
      <p class="muted" id="chart-note"></p>
      ${selected ? cadSchematic(sample, latest.vehicle) : ""}`;
  },
  async alerts() {
    const id = orgId();
    const from = state.alertFrom || localInput(Date.now() - 24 * 3600 * 1000);
    const to = state.alertTo || localInput(Date.now());
    const data = id ? await api(`/api/alerts?organizationId=${id}&from=${encodeURIComponent(isoFromLocal(from))}&to=${encodeURIComponent(isoFromLocal(to))}`) : { vehicles: [], events: [] };
    const cars = (data.vehicles || []).map((item) => `<tr>
      <td class="mono">${esc(item.vehicle.id)}</td>
      <td><span class="plate">${esc(item.vehicle.plate)}</span></td>
      <td>${esc(vehicleTitle(item.vehicle) || item.vehicle.brand)}</td>
      <td>${esc(item.count)}</td>
      <td>${(item.metrics || []).map(esc).join(", ")}</td>
      <td>${when(item.lastAt)}</td>
    </tr>`);
    const events = (data.events || []).map((item) => `<tr>
      <td>${when(item.happenedAt)}</td>
      <td><span class="plate">${esc(item.plate)}</span></td>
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
      L.polyline(points, { color: "#5CE1E6", weight: 4 }).addTo(map);
    }
    if (points.length) {
      const first = state.trackPoints[0];
      const last = state.trackPoints[state.trackPoints.length - 1];
      L.circleMarker(points[0], { radius: 8, color: "#34D399", fillColor: "#34D399", fillOpacity: 0.9 })
        .addTo(map)
        .bindPopup(`Старт<br>${when(first.t)}`);
      L.circleMarker(points[points.length - 1], { radius: 8, color: "#FB7185", fillColor: "#FB7185", fillOpacity: 0.9 })
        .addTo(map)
        .bindPopup(`Финиш<br>${when(last.t)}${last.speed == null ? "" : `<br>${esc(last.speed)} км/ч`}`);
    }
  } else {
    const vehicles = (state.lists.vehicle || []).filter((vehicle) => vehicle.latitude != null && vehicle.longitude != null);
    vehicles.forEach((vehicle) => {
      const point = [Number(vehicle.latitude), Number(vehicle.longitude)];
      bounds.push(point);
      L.marker(point).addTo(map).bindPopup(
        `<strong class="plate">${esc(vehicle.plate)}</strong><br>${esc(vehicleTitle(vehicle) || vehicle.brand)}<br>${obdMark(vehicle)}<br>${when(vehicle.lastSeenAt)}`,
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

function haversineKm(lat1, lon1, lat2, lon2) {
  const toRad = (value) => (value * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a = Math.sin(dLat / 2) ** 2
    + Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) ** 2;
  return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function buildTrackIndex(points) {
  const track = (points || []).map((point) => ({
    t: new Date(point.t).getTime(),
    latitude: Number(point.latitude),
    longitude: Number(point.longitude),
    speed: point.speed,
    dist: 0,
  })).filter((point) => !Number.isNaN(point.t) && !Number.isNaN(point.latitude) && !Number.isNaN(point.longitude));
  for (let i = 1; i < track.length; i += 1) {
    track[i].dist = track[i - 1].dist + haversineKm(
      track[i - 1].latitude,
      track[i - 1].longitude,
      track[i].latitude,
      track[i].longitude,
    );
  }
  return track;
}

function nearestTrackPoint(track, time) {
  if (!track.length) return null;
  let best = track[0];
  track.forEach((point) => {
    if (Math.abs(point.t - time) < Math.abs(best.t - time)) best = point;
  });
  return best;
}

function distanceAtTime(track, time) {
  if (!track.length) return null;
  if (time <= track[0].t) return track[0].dist;
  if (time >= track[track.length - 1].t) return track[track.length - 1].dist;
  for (let i = 1; i < track.length; i += 1) {
    if (track[i].t >= time) {
      const left = track[i - 1];
      const right = track[i];
      const span = right.t - left.t || 1;
      return left.dist + ((time - left.t) / span) * (right.dist - left.dist);
    }
  }
  return track[track.length - 1].dist;
}

function locatePoint(point, track) {
  const time = new Date(point.t).getTime();
  if (point.latitude != null && point.longitude != null) {
    return {
      latitude: Number(point.latitude),
      longitude: Number(point.longitude),
      dist: distanceAtTime(track, time),
      t: time,
    };
  }
  const nearest = nearestTrackPoint(track, time);
  if (!nearest) return { latitude: null, longitude: null, dist: null, t: time };
  return { latitude: nearest.latitude, longitude: nearest.longitude, dist: nearest.dist, t: time };
}

function paintSpark(canvas, points) {
  if (!canvas) return;
  const rect = canvas.getBoundingClientRect();
  const dpr = window.devicePixelRatio || 1;
  const width = Math.max(40, Math.floor(rect.width));
  const height = 36;
  canvas.width = Math.floor(width * dpr);
  canvas.height = Math.floor(height * dpr);
  canvas.style.height = `${height}px`;
  const ctx = canvas.getContext("2d");
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, width, height);
  if (!points.length) return;
  const values = points.map((point) => Number(point.v));
  let min = Math.min(...values);
  let max = Math.max(...values);
  if (min === max) {
    min -= 1;
    max += 1;
  }
  ctx.strokeStyle = "#5CE1E6";
  ctx.fillStyle = "#5CE1E6";
  ctx.lineWidth = 1.4;
  ctx.beginPath();
  points.forEach((point, index) => {
    const x = points.length === 1 ? width / 2 : (index / (points.length - 1)) * (width - 2) + 1;
    const y = height - 3 - ((Number(point.v) - min) / (max - min)) * (height - 6);
    if (index) ctx.lineTo(x, y);
    else ctx.moveTo(x, y);
  });
  ctx.stroke();
  if (points.length === 1) {
    ctx.beginPath();
    ctx.arc(width / 2, height / 2, 2.4, 0, Math.PI * 2);
    ctx.fill();
  }
}

function chartXLabel(chart, value) {
  if (chart.xMode === "dist") return `${chartTick(value)} км`;
  return chartTime(value, chart.width < 520).replace(",", "");
}

function paintChart(chart, hoverIndex = -1, hoverX = null) {
  if (!chart) return;
  const { ctx, width, height, dpr, points, metric, plot } = chart;
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, width, height);
  ctx.fillStyle = "rgba(6, 22, 42, 0.35)";
  ctx.fillRect(0, 0, width, height);
  const xAt = (value) => plot.left + ((value - chart.xMin) / chart.xSpan) * plot.width;
  (chart.offBands || []).forEach((gap) => {
    const left = Math.max(plot.left, xAt(gap.from));
    const right = Math.min(plot.left + plot.width, xAt(gap.to));
    if (right <= left) return;
    ctx.fillStyle = "rgba(251, 113, 133, 0.22)";
    ctx.fillRect(left, plot.top, right - left, plot.height);
  });
  ctx.strokeStyle = "rgba(165, 212, 255, 0.34)";
  ctx.lineWidth = 1;
  ctx.strokeRect(plot.left, plot.top, plot.width, plot.height);
  ctx.font = "10px JetBrains Mono, ui-monospace, monospace";
  ctx.fillStyle = "#76A9DA";
  ctx.textAlign = "right";
  ctx.textBaseline = "middle";
  chart.yTicks.forEach((tick) => {
    const y = plot.top + (1 - (tick - chart.yMin) / chart.ySpan) * plot.height;
    ctx.strokeStyle = "rgba(148, 206, 255, 0.18)";
    ctx.beginPath();
    ctx.moveTo(plot.left, y);
    ctx.lineTo(plot.left + plot.width, y);
    ctx.stroke();
    ctx.fillStyle = "#76A9DA";
    ctx.fillText(chartTick(tick), plot.left - 8, y);
  });
  ctx.textAlign = "center";
  ctx.textBaseline = "top";
  chart.xTicks.forEach((tick) => {
    const x = xAt(tick);
    ctx.strokeStyle = "rgba(148, 206, 255, 0.18)";
    ctx.beginPath();
    ctx.moveTo(x, plot.top);
    ctx.lineTo(x, plot.top + plot.height);
    ctx.stroke();
    ctx.fillStyle = "#76A9DA";
    ctx.fillText(chartXLabel(chart, tick), x, plot.top + plot.height + 8);
  });
  ctx.save();
  ctx.translate(14, plot.top + plot.height / 2);
  ctx.rotate(-Math.PI / 2);
  ctx.fillStyle = "#5CE1E6";
  ctx.textAlign = "center";
  ctx.fillText(`${metric.title}, ${metric.unit}`, 0, 0);
  ctx.restore();
  ctx.fillStyle = "#76A9DA";
  ctx.textAlign = "left";
  ctx.fillText(chart.xMode === "dist" ? "Расстояние" : "Время", plot.left, 4);
  const xy = points.map((point) => ({
    x: xAt(point.x),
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
      fill.addColorStop(0, "rgba(92, 225, 230, 0.28)");
      fill.addColorStop(1, "rgba(92, 225, 230, 0.02)");
      ctx.beginPath();
      segment.forEach((item, index) => index ? ctx.lineTo(item.x, item.y) : ctx.moveTo(item.x, item.y));
      ctx.lineTo(segment[segment.length - 1].x, plot.top + plot.height);
      ctx.lineTo(segment[0].x, plot.top + plot.height);
      ctx.closePath();
      ctx.fillStyle = fill;
      ctx.fill();
    }
    ctx.strokeStyle = "#5CE1E6";
    ctx.lineWidth = 2;
    ctx.beginPath();
    segment.forEach((item, index) => index ? ctx.lineTo(item.x, item.y) : ctx.moveTo(item.x, item.y));
    ctx.stroke();
    if (segment.length === 1) {
      ctx.fillStyle = "#5CE1E6";
      ctx.beginPath();
      ctx.arc(segment[0].x, segment[0].y, 5, 0, Math.PI * 2);
      ctx.fill();
    }
  });
  if (hoverX != null) {
    const x = xAt(hoverX);
    ctx.strokeStyle = "#5CE1E6";
    ctx.setLineDash([4, 4]);
    ctx.beginPath();
    ctx.moveTo(x, plot.top);
    ctx.lineTo(x, plot.top + plot.height);
    ctx.stroke();
    ctx.setLineDash([]);
  }
  if (hoverIndex >= 0 && xy[hoverIndex]) {
    const item = xy[hoverIndex];
    ctx.fillStyle = "#F0F7FF";
    ctx.beginPath();
    ctx.arc(item.x, item.y, 4.5, 0, Math.PI * 2);
    ctx.fill();
    ctx.strokeStyle = "#5CE1E6";
    ctx.stroke();
  }
  chart.xy = xy;
}

function highlightChartPlace(time, source) {
  const track = state.chartTrack || [];
  if (time == null) {
    if (state.chartHoverMarker) state.chartHoverMarker.setStyle({ opacity: 0, fillOpacity: 0 });
    return;
  }
  const nearest = nearestTrackPoint(track, time);
  const marker = state.chartHoverMarker;
  if (marker && nearest) {
    marker.setLatLng([nearest.latitude, nearest.longitude]);
    marker.setStyle({ opacity: 1, fillOpacity: 0.95 });
  } else if (marker) {
    marker.setStyle({ opacity: 0, fillOpacity: 0 });
  }
  [state.chart, state.chartDist].forEach((chart) => {
    if (!chart) return;
    let best = -1;
    chart.points.forEach((point, index) => {
      const pointTime = new Date(point.t).getTime();
      if (best < 0 || Math.abs(pointTime - time) < Math.abs(new Date(chart.points[best].t).getTime() - time)) best = index;
    });
    const hoverX = best >= 0 ? chart.points[best].x : null;
    if (chart !== source) paintChart(chart, best, hoverX);
  });
}

function bindChartHover(chart, tipId) {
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
      highlightChartPlace(null, chart);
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
    const place = locatePoint(point, state.chartTrack || []);
    const coords = place.latitude == null ? "нет координат" : `${place.latitude.toFixed(5)}, ${place.longitude.toFixed(5)}`;
    const dist = place.dist == null ? "" : `<br>Путь: ${esc(chartTick(place.dist))} км`;
    tip.innerHTML = `<strong>${esc(chart.metric.title)}</strong><br>Время: ${esc(chartTime(point.t))}<br>Значение: ${esc(chartTick(Number(point.v)))} ${esc(chart.metric.unit)}<br>${esc(coords)}${dist}`;
    const left = Math.min(Math.max(chart.xy[best].x + 12, 8), rect.width - 200);
    const top = Math.min(Math.max(chart.xy[best].y - 56, 8), rect.height - 92);
    tip.style.left = `${left}px`;
    tip.style.top = `${top}px`;
    highlightChartPlace(new Date(point.t).getTime(), chart);
  };
  canvas.onmouseleave = () => {
    tip.hidden = true;
    paintChart(chart, -1);
    paintChart(state.chart, -1);
    paintChart(state.chartDist, -1);
    if (state.chartHoverMarker) state.chartHoverMarker.setStyle({ opacity: 0, fillOpacity: 0 });
  };
}

function prepareChart(canvas, data, points, xMode, track) {
  const rect = canvas.getBoundingClientRect();
  const dpr = window.devicePixelRatio || 1;
  const cssWidth = Math.max(320, Math.floor(rect.width));
  const cssHeight = 360;
  canvas.width = Math.floor(cssWidth * dpr);
  canvas.height = Math.floor(cssHeight * dpr);
  canvas.style.height = `${cssHeight}px`;
  const plot = { left: 64, top: 22, width: cssWidth - 84, height: cssHeight - 66 };
  const mapped = points.map((point) => {
    const place = locatePoint(point, track);
    const time = new Date(point.t).getTime();
    return {
      ...point,
      x: xMode === "dist" ? place.dist : time,
      latitude: place.latitude,
      longitude: place.longitude,
      dist: place.dist,
    };
  }).filter((point) => point.x != null && !Number.isNaN(point.x));
  const values = mapped.map((point) => Number(point.v));
  let yMin = values.length ? Math.min(...values) : 0;
  let yMax = values.length ? Math.max(...values) : 1;
  if (yMin === yMax) {
    yMin -= 1;
    yMax += 1;
  }
  const pad = (yMax - yMin) * 0.08;
  yMin -= pad;
  yMax += pad;
  let xMin;
  let xMax;
  if (xMode === "dist") {
    xMin = 0;
    xMax = track.length ? track[track.length - 1].dist : 1;
    if (xMax <= 0) xMax = 1;
  } else {
    xMin = new Date(data.from).getTime();
    xMax = new Date(data.to).getTime();
    if (Number.isNaN(xMin) || Number.isNaN(xMax) || xMin === xMax) {
      const times = mapped.map((point) => point.x);
      xMin = times.length ? Math.min(...times) : Date.now() - 3600_000;
      xMax = times.length ? Math.max(...times) : Date.now();
    }
  }
  const xSpan = Math.max(xMax - xMin, xMode === "dist" ? 0.01 : 1);
  const yTicks = niceTicks(yMin, yMax, 5);
  yMin = Math.min(yMin, yTicks[0]);
  yMax = Math.max(yMax, yTicks[yTicks.length - 1]);
  const xTicks = [];
  const xCount = cssWidth < 520 ? 3 : 6;
  for (let i = 0; i < xCount; i += 1) xTicks.push(xMin + (xSpan * i) / Math.max(xCount - 1, 1));
  const offBands = (data.off || []).map((gap) => {
    if (xMode === "dist") {
      return {
        from: distanceAtTime(track, new Date(gap.from).getTime()) ?? 0,
        to: distanceAtTime(track, new Date(gap.to).getTime()) ?? 0,
      };
    }
    return { from: new Date(gap.from).getTime(), to: new Date(gap.to).getTime() };
  });
  return {
    canvas,
    ctx: canvas.getContext("2d"),
    width: cssWidth,
    height: cssHeight,
    dpr,
    points: mapped,
    off: data.off || [],
    offBands,
    metric: data.metric,
    plot,
    yMin,
    ySpan: yMax - yMin || 1,
    xMin,
    xSpan,
    yTicks,
    xTicks,
    xMode,
  };
}

function drawChartMap() {
  const node = document.getElementById("chart-map");
  const note = document.getElementById("chart-map-note");
  if (!node || typeof L === "undefined") return;
  if (state.chartMap) {
    state.chartMap.remove();
    state.chartMap = null;
  }
  const map = L.map(node, { scrollWheelZoom: true });
  L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
    attribution: "&copy; OpenStreetMap",
    maxZoom: 19,
  }).addTo(map);
  const track = state.chartTrack || [];
  const latlngs = track.map((point) => [point.latitude, point.longitude]);
  if (latlngs.length > 1) L.polyline(latlngs, { color: "#5CE1E6", weight: 4 }).addTo(map);
  if (latlngs.length) {
    L.circleMarker(latlngs[0], { radius: 7, color: "#34D399", fillColor: "#34D399", fillOpacity: 0.9 }).addTo(map);
    L.circleMarker(latlngs[latlngs.length - 1], { radius: 7, color: "#FB7185", fillColor: "#FB7185", fillOpacity: 0.9 }).addTo(map);
    map.fitBounds(latlngs, { padding: [24, 24] });
  } else {
    map.setView([55.75, 37.62], 10);
  }
  state.chartHoverMarker = L.circleMarker(latlngs[0] || [55.75, 37.62], {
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
    highlightChartPlace(best.t, null);
    paintChart(state.chart, -1, state.chart?.xMode === "dist" ? best.dist : best.t);
    const timeChart = state.chart;
    if (timeChart?.points.length) {
      let bestIndex = 0;
      timeChart.points.forEach((point, index) => {
        if (Math.abs(new Date(point.t).getTime() - best.t) < Math.abs(new Date(timeChart.points[bestIndex].t).getTime() - best.t)) {
          bestIndex = index;
        }
      });
      paintChart(timeChart, bestIndex, new Date(timeChart.points[bestIndex].t).getTime());
    }
    const distChart = state.chartDist;
    if (distChart?.points.length) {
      let bestIndex = 0;
      distChart.points.forEach((point, index) => {
        if (Math.abs((point.dist ?? 0) - best.dist) < Math.abs((distChart.points[bestIndex].dist ?? 0) - best.dist)) {
          bestIndex = index;
        }
      });
      paintChart(distChart, bestIndex, distChart.points[bestIndex].x);
    }
    if (state.chartHoverMarker) {
      state.chartHoverMarker.setLatLng([best.latitude, best.longitude]);
      state.chartHoverMarker.setStyle({ opacity: 1, fillOpacity: 0.95 });
    }
  });
  map.on("mouseout", () => {
    paintChart(state.chart, -1);
    paintChart(state.chartDist, -1);
    if (state.chartHoverMarker) state.chartHoverMarker.setStyle({ opacity: 0, fillOpacity: 0 });
  });
  state.chartMap = map;
  if (note) {
    note.textContent = track.length
      ? `Маршрут за период: ${track.length} точек, ${chartTick(track[track.length - 1].dist)} км. Наведите курсор на график или карту.`
      : "За период нет точек маршрута";
  }
  setTimeout(() => map.invalidateSize(), 50);
}

function drawSelectedCharts() {
  const pack = state.chartPack;
  if (!pack) return;
  const metricKey = state.chartMetric || "speed";
  const data = pack.series[metricKey];
  const canvas = document.getElementById("chart");
  const distCanvas = document.getElementById("chart-dist");
  if (!data || !canvas || !distCanvas) return;
  state.chart = prepareChart(canvas, data, data.points || [], "time", pack.track);
  state.chartDist = prepareChart(distCanvas, data, data.points || [], "dist", pack.track);
  paintChart(state.chart, -1);
  paintChart(state.chartDist, -1);
  bindChartHover(state.chart, "chart-tip");
  bindChartHover(state.chartDist, "chart-dist-tip");
  const stats = document.getElementById("chart-stats");
  const note = document.getElementById("chart-note");
  const points = data.points || [];
  const values = points.map((point) => Number(point.v));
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
  note.textContent = `${data.metric.title}: ${points.length} точек с ${chartTime(points[0].t)} по ${chartTime(points[points.length - 1].t)}. Наведите курсор на график, чтобы увидеть время, значение и место.${offCount ? " Красным отмечены периоды, когда машина считалась выключенной: показаний не было больше 3 минут." : ""}`;
}

async function drawChart() {
  const canvas = document.getElementById("chart");
  if (!canvas) return;
  const form = document.getElementById("chart-form");
  const vehicleId = form.vehicleId.value;
  if (!vehicleId) return;
  const from = isoFromLocal(form.from.value);
  const to = isoFromLocal(form.to.value);
  const query = `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`;
  const series = {};
  const metrics = state.chartMetrics?.length ? state.chartMetrics : state.metrics;
  await Promise.all(metrics.map(async (metric) => {
    series[metric.key] = await api(`/api/vehicles/${vehicleId}/series?metric=${encodeURIComponent(metric.key)}&${query}`);
  }));
  const trackData = await api(`/api/vehicles/${vehicleId}/track?${query}`);
  const track = buildTrackIndex(trackData.points || []);
  state.chartPack = { series, track };
  state.chartTrack = track;
  metrics.forEach((metric) => {
    paintSpark(document.querySelector(`[data-spark="${metric.key}"]`), series[metric.key]?.points || []);
  });
  if (!state.chartMetric) state.chartMetric = "speed";
  const select = document.getElementById("chart-metric");
  if (select) select.value = state.chartMetric;
  drawSelectedCharts();
  drawChartMap();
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
    if (state.panel === "dashboards") {
      state.dashId = null;
      state.dashBoard = null;
    }
    document.querySelectorAll(".side nav button").forEach((item) => item.classList.toggle("active", item === button));
    render();
  });
});

document.getElementById("org").addEventListener("change", () => {
  state.orgId = orgId();
  state.dashId = null;
  state.dashBoard = null;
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
          model: field(form, "model"),
          plate: field(form, "plate"),
          autoLogin: field(form, "autoLogin"),
          params: selectedParams(form),
        }),
      });
    }
    await loadOrgs();
    await render();
  } catch (error) {
    showError(error);
  }
});

document.getElementById("view").addEventListener("change", (event) => {
  if (event.target.id !== "chart-metric") return;
  state.chartMetric = event.target.value;
  document.querySelectorAll(".live .panel").forEach((panel) => {
    panel.classList.toggle("active", panel.dataset.metric === state.chartMetric);
  });
  drawSelectedCharts();
});

document.getElementById("view").addEventListener("click", async (event) => {
  const metricCard = event.target.closest("[data-metric]");
  if (metricCard && state.panel === "charts") {
    state.chartMetric = metricCard.dataset.metric;
    const select = document.getElementById("chart-metric");
    if (select) select.value = state.chartMetric;
    document.querySelectorAll(".live .panel").forEach((panel) => {
      panel.classList.toggle("active", panel.dataset.metric === state.chartMetric);
    });
    drawSelectedCharts();
    return;
  }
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
      const vehicle = (state.lists.vehicle || []).find((item) => String(item.id) === String(vehicleId));
      const list = await api("/api/vehicles/" + vehicleId + "/rules");
      state.lists.rule = list;
      const rows = list.map((rule) => `<tr>
        <td>${esc(rule.title)}</td>
        <td>${esc(rule.threshold)} ${esc(rule.unit)}</td>
        <td>${rule.enabled ? "включён" : "выключен"}</td>
        <td class="actions-cell"><button type="button" class="danger" data-delete-rule="${rule.id}">Удалить</button></td>
      </tr>`).join("");
      openDialog("Пороги автомобиля", `
        <label>Показание<select name="metric">${metricOptions("speed", vehicle?.metrics || state.metrics)}</select></label>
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
        openDialog("Автомобиль", vehicleForm(vehicle), async (form) => {
          await api("/api/vehicles/" + id, {
            method: "PUT",
            body: JSON.stringify({
              brand: field(form, "brand"),
              model: field(form, "model"),
              plate: field(form, "plate"),
              autoLogin: field(form, "autoLogin"),
              params: selectedParams(form),
            }),
          });
        });
        bindVehicleForm(document.getElementById("dialog-body"), vehicle);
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
    state.catalog = cfg.catalog || await api("/api/catalog/vehicles");
    await loadOrgs();
    await render();
  } catch (error) {
    showError(error);
  }
})();
