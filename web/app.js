(() => {
  'use strict';

  const STORAGE_KEY = 'cronoplan_activities_v1';
  const SYNC_META_KEY = 'cronoplan_sync_meta_v1';
  const DEFAULT_GOOGLE_CLIENT_ID = '1006522065437-7gfquu0vedqlr7i4gag9ved3res5i746.apps.googleusercontent.com';
  const CALENDAR_SCOPE = 'https://www.googleapis.com/auth/calendar';
  const CALENDAR_API = 'https://www.googleapis.com/calendar/v3/calendars/primary/events';

  const THIRTY_MIN = 30 * 60 * 1000;
  const TWO_HOURS = 2 * 60 * 60 * 1000;

  let activities = [];
  let currentFilter = 'all';
  let currentCalDate = new Date();
  let selectedDateStr = toLocalDateKey(new Date());
  let pipWindow = null;
  let wakeLock = null;
  let focusIndexOffset = 0;
  let deferredInstallPrompt = null;

  // Google OAuth state (in-memory token + persisted client ID)
  let googleAccessToken = null;
  let tokenClient = null;
  let syncMeta = loadSyncMeta();

  // ---- Urgency Engine (mirrors Android UrgencyCalculator.kt) ----
  function calculateSnapshot(activity, now = Date.now()) {
    if (activity.isCompleted) {
      return {
        remainingMillis: 0,
        remainingFraction: 0,
        urgency: 'completed',
        badgeLabel: 'COMPLETADA',
        formatted: '00:00:00',
        subtitle: 'Actividad concluida'
      };
    }

    const total = Math.max(60000, activity.endTimeMillis - activity.startTimeMillis);
    const remaining = activity.endTimeMillis - now;

    if (remaining <= 0) {
      return {
        remainingMillis: remaining,
        remainingFraction: 0,
        urgency: 'overdue',
        badgeLabel: 'VENCIDA',
        formatted: '-' + formatDuration(Math.abs(remaining)),
        subtitle: 'Tiempo límite superado'
      };
    }

    const fraction = Math.max(0, Math.min(1, remaining / total));
    let urgency = 'green';
    let badgeLabel = 'EN TIEMPO';

    if (remaining <= THIRTY_MIN || fraction <= 0.2) {
      urgency = 'red';
      badgeLabel = '¡URGENTE!';
    } else if (remaining <= TWO_HOURS || fraction <= 0.5) {
      urgency = 'yellow';
      badgeLabel = 'ATENCIÓN';
    }

    let subtitle = 'Buen margen disponible';
    if (now < activity.startTimeMillis) {
      subtitle = `Inicia en ${formatCompact(activity.startTimeMillis - now)} · límite en ${formatCompact(remaining)}`;
    } else if (urgency === 'red') {
      subtitle = 'Recta final — enfócate para concluir';
    } else if (urgency === 'yellow') {
      subtitle = 'Avanza ahora antes de entrar en zona roja';
    }

    return {
      remainingMillis: remaining,
      remainingFraction: fraction,
      urgency,
      badgeLabel,
      formatted: formatDuration(remaining),
      subtitle
    };
  }

  function formatDuration(ms) {
    const totalSec = Math.max(0, Math.floor(ms / 1000));
    const days = Math.floor(totalSec / 86400);
    const hours = Math.floor((totalSec % 86400) / 3600);
    const mins = Math.floor((totalSec % 3600) / 60);
    const secs = totalSec % 60;
    const pad = (n) => String(n).padStart(2, '0');
    if (days > 0) return `${days}d ${pad(hours)}h ${pad(mins)}m`;
    if (hours > 0) return `${pad(hours)}:${pad(mins)}:${pad(secs)}`;
    return `${pad(mins)}:${pad(secs)}`;
  }

  function formatCompact(ms) {
    const totalMin = Math.max(1, Math.floor(ms / 60000));
    const d = Math.floor(totalMin / 1440);
    const h = Math.floor((totalMin % 1440) / 60);
    const m = totalMin % 60;
    if (d > 0) return `${d}d ${h}h`;
    if (h > 0) return `${h}h ${m}m`;
    return `${m}m`;
  }

  function toLocalDateKey(date) {
    const y = date.getFullYear();
    const m = String(date.getMonth() + 1).padStart(2, '0');
    const d = String(date.getDate()).padStart(2, '0');
    return `${y}-${m}-${d}`;
  }

  function toDateTimeLocalValue(ms) {
    const d = new Date(ms);
    const pad = (n) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
  }

  // ---- Storage & Sample Data ----
  function createSampleActivities() {
    const now = Date.now();
    const min = 60 * 1000;
    const hour = 60 * min;
    const day = 24 * hour;
    return [
      {
        id: 'sample-1',
        googleEventId: null,
        title: 'Entregar reporte semanal',
        description: 'Revisar métricas finales y enviar documento antes del cierre.',
        category: 'Entrega',
        startTimeMillis: now - 2 * hour,
        endTimeMillis: now + 24 * min,
        isCompleted: false,
        isPinnedToWidget: true,
        syncStatus: 'LOCAL_ONLY',
        updatedAtMillis: now
      },
      {
        id: 'sample-2',
        googleEventId: null,
        title: 'Preparar presentación de proyecto',
        description: 'Ajustar diapositivas y demo técnica.',
        category: 'Trabajo',
        startTimeMillis: now - hour,
        endTimeMillis: now + 95 * min,
        isCompleted: false,
        isPinnedToWidget: false,
        syncStatus: 'LOCAL_ONLY',
        updatedAtMillis: now
      },
      {
        id: 'sample-3',
        googleEventId: null,
        title: 'Sesión de estudio intensivo',
        description: 'Completar práctica y resumen de apuntes.',
        category: 'Estudio',
        startTimeMillis: now,
        endTimeMillis: now + 6 * hour,
        isCompleted: false,
        isPinnedToWidget: false,
        syncStatus: 'LOCAL_ONLY',
        updatedAtMillis: now
      },
      {
        id: 'sample-4',
        googleEventId: null,
        title: 'Entrega final de módulo',
        description: 'Subir repositorio y validar pruebas de integración.',
        category: 'Entrega',
        startTimeMillis: now,
        endTimeMillis: now + 2 * day + 4 * hour,
        isCompleted: false,
        isPinnedToWidget: false,
        syncStatus: 'LOCAL_ONLY',
        updatedAtMillis: now
      }
    ];
  }

  function loadActivities() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (!raw) {
        const samples = createSampleActivities();
        localStorage.setItem(STORAGE_KEY, JSON.stringify(samples));
        return samples;
      }
      return JSON.parse(raw);
    } catch {
      return createSampleActivities();
    }
  }

  function saveActivities() {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(activities));
    renderAll();
  }

  function loadSyncMeta() {
    try {
      const parsed = JSON.parse(localStorage.getItem(SYNC_META_KEY));
      if (parsed) {
        if (!parsed.clientId) parsed.clientId = DEFAULT_GOOGLE_CLIENT_ID;
        return parsed;
      }
    } catch { /* ignore */ }
    return {
      clientId: DEFAULT_GOOGLE_CLIENT_ID,
      lastSync: 0,
      statusText: 'Listo para conectar con Google Calendar (modo local activo)'
    };
  }

  function saveSyncMeta() {
    localStorage.setItem(SYNC_META_KEY, JSON.stringify(syncMeta));
    renderSyncStatus();
  }

  function getActiveOrdered() {
    return activities
      .filter((a) => !a.isCompleted && a.syncStatus !== 'PENDING_DELETE')
      .sort((a, b) => {
        if (a.isPinnedToWidget !== b.isPinnedToWidget) return a.isPinnedToWidget ? -1 : 1;
        return a.endTimeMillis - b.endTimeMillis;
      });
  }

  function getPrimaryActivity() {
    const active = getActiveOrdered();
    if (active.length === 0) return null;
    const idx = ((focusIndexOffset % active.length) + active.length) % active.length;
    return active[idx];
  }

  // ---- Toast ----
  let toastTimer = null;
  function showToast(msg) {
    const el = document.getElementById('toast');
    el.textContent = msg;
    el.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.remove('show'), 3200);
  }

  // ---- Rendering ----
  function renderHero() {
    const container = document.getElementById('heroContainer');
    const active = getActiveOrdered();
    const hero = active[0];

    if (!hero) {
      container.innerHTML = `
        <div class="hero-card">
          <div class="hero-title">¡Todo al día!</div>
          <p style="color:var(--muted);margin-bottom:14px;">No tienes actividades pendientes. Programa una nueva para activar tu cuenta regresiva.</p>
          <button class="btn btn-primary" onclick="window.__openNew()">+ Nueva Actividad</button>
        </div>
      `;
      return;
    }

    const snap = calculateSnapshot(hero);
    const pct = Math.round(snap.remainingFraction * 100);
    const deadlineStr = new Date(hero.endTimeMillis).toLocaleString('es-MX', {
      weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit'
    });

    container.innerHTML = `
      <div class="hero-card urgency-${snap.urgency}">
        <div class="hero-top">
          <span class="badge ${snap.urgency}">${snap.badgeLabel}</span>
          <span class="hero-meta">${hero.isPinnedToWidget ? '📌 Fijada en Gadget · ' : ''}${escapeHtml(hero.category)}</span>
        </div>
        <div class="hero-title">${escapeHtml(hero.title)}</div>
        <div class="hero-timer">${snap.formatted}</div>
        <div class="progress-track">
          <div class="progress-fill ${snap.urgency}" style="width:${pct}%"></div>
        </div>
        <div class="hero-subrow">
          <span>${escapeHtml(snap.subtitle)} (${pct}% restante)</span>
          <strong>Límite: ${deadlineStr}</strong>
        </div>
        <div class="hero-actions">
          <button class="btn btn-gadget" data-action="complete" data-id="${hero.id}">✓ Concluir</button>
          <button class="btn" data-action="pin" data-id="${hero.id}">${hero.isPinnedToWidget ? '📌 Fijada' : '📌 Fijar en Gadget'}</button>
          <button class="btn" data-action="edit" data-id="${hero.id}">✎ Editar</button>
        </div>
      </div>
    `;
  }

  function renderActivityList() {
    const listEl = document.getElementById('activityList');
    const todayKey = toLocalDateKey(new Date());
    const visible = activities.filter((a) => a.syncStatus !== 'PENDING_DELETE');

    let filtered = visible;
    if (currentFilter === 'all') {
      filtered = visible.filter((a) => !a.isCompleted);
    } else if (currentFilter === 'urgent') {
      filtered = visible.filter((a) => {
        if (a.isCompleted) return false;
        const u = calculateSnapshot(a).urgency;
        return u === 'red' || u === 'yellow' || u === 'overdue';
      });
    } else if (currentFilter === 'today') {
      filtered = visible.filter((a) => !a.isCompleted && toLocalDateKey(new Date(a.endTimeMillis)) === todayKey);
    } else if (currentFilter === 'completed') {
      filtered = visible.filter((a) => a.isCompleted);
    }

    filtered.sort((a, b) => a.endTimeMillis - b.endTimeMillis);

    if (filtered.length === 0) {
      listEl.innerHTML = `<p style="color:var(--muted);padding:16px 4px;">No hay actividades en esta vista.</p>`;
      return;
    }

    listEl.innerHTML = filtered.map((a) => {
      const snap = calculateSnapshot(a);
      const pct = Math.round(snap.remainingFraction * 100);
      const syncTag = a.syncStatus === 'SYNCED' ? ' · ☁ Google' : '';
      return `
        <div class="activity-card">
          <div class="activity-row">
            <span class="dot ${snap.urgency}"></span>
            <div class="activity-info" style="cursor:pointer;" data-action="edit" data-id="${a.id}">
              <div class="activity-title ${a.isCompleted ? 'done' : ''}">${escapeHtml(a.title)}</div>
              <div class="activity-meta">
                <span>${escapeHtml(a.category)}</span>
                <span>· ${snap.badgeLabel}${syncTag}</span>
              </div>
            </div>
            <div class="activity-timer ${snap.urgency}">${snap.formatted}</div>
            <div class="activity-controls">
              <button class="icon-btn ${a.isPinnedToWidget ? 'pinned' : ''}" title="Fijar en Gadget" data-action="pin" data-id="${a.id}">📌</button>
              <button class="icon-btn" title="Completar" data-action="complete" data-id="${a.id}">${a.isCompleted ? '↩' : '✓'}</button>
            </div>
          </div>
          ${!a.isCompleted ? `
            <div class="progress-track mini-progress">
              <div class="progress-fill ${snap.urgency}" style="width:${pct}%"></div>
            </div>
          ` : ''}
        </div>
      `;
    }).join('');
  }

  function renderCalendar() {
    const year = currentCalDate.getFullYear();
    const month = currentCalDate.getMonth();
    const monthLabel = new Date(year, month, 1).toLocaleDateString('es-MX', { month: 'long', year: 'numeric' });
    document.getElementById('calMonthLabel').textContent = monthLabel;

    const firstDay = new Date(year, month, 1);
    const startWeekday = (firstDay.getDay() + 6) % 7; // Monday = 0
    const daysInMonth = new Date(year, month + 1, 0).getDate();
    const todayKey = toLocalDateKey(new Date());

    const byDate = {};
    for (const a of activities) {
      if (a.syncStatus === 'PENDING_DELETE') continue;
      const key = toLocalDateKey(new Date(a.endTimeMillis));
      if (!byDate[key]) byDate[key] = [];
      byDate[key].push(a);
    }

    let html = '';
    for (let i = 0; i < startWeekday; i++) {
      html += `<div class="cal-day empty"></div>`;
    }
    for (let day = 1; day <= daysInMonth; day++) {
      const dateObj = new Date(year, month, day);
      const key = toLocalDateKey(dateObj);
      const dayItems = byDate[key] || [];
      const dots = dayItems.slice(0, 3).map((item) => {
        const u = calculateSnapshot(item).urgency;
        const color = u === 'green' ? '#10b981' : u === 'yellow' ? '#f59e0b' : u === 'completed' ? '#64748b' : '#ef4444';
        return `<span style="background:${color}"></span>`;
      }).join('');

      const classes = ['cal-day'];
      if (key === todayKey) classes.push('today');
      if (key === selectedDateStr) classes.push('selected');

      html += `
        <button class="${classes.join(' ')}" data-date="${key}">
          <span>${day}</span>
          <div class="cal-dots">${dots}</div>
        </button>
      `;
    }
    document.getElementById('calGrid').innerHTML = html;

    // Selected day agenda
    const [sy, sm, sd] = selectedDateStr.split('-').map(Number);
    const selDate = new Date(sy, sm - 1, sd);
    document.getElementById('selectedDayTitle').textContent = selDate.toLocaleDateString('es-MX', {
      weekday: 'long', day: 'numeric', month: 'long'
    });

    const dayList = (byDate[selectedDateStr] || []).sort((a, b) => a.endTimeMillis - b.endTimeMillis);
    const listEl = document.getElementById('selectedDayList');
    if (dayList.length === 0) {
      listEl.innerHTML = `<p style="color:var(--muted);">Sin actividades programadas para este día.</p>`;
    } else {
      listEl.innerHTML = dayList.map((a) => {
        const snap = calculateSnapshot(a);
        const startT = new Date(a.startTimeMillis).toLocaleTimeString('es-MX', { hour: '2-digit', minute: '2-digit' });
        const endT = new Date(a.endTimeMillis).toLocaleTimeString('es-MX', { hour: '2-digit', minute: '2-digit' });
        return `
          <div class="activity-card" style="cursor:pointer;" data-action="edit" data-id="${a.id}">
            <div class="activity-row">
              <span class="dot ${snap.urgency}"></span>
              <div class="activity-info">
                <div class="activity-title ${a.isCompleted ? 'done' : ''}">${escapeHtml(a.title)}</div>
                <div class="activity-meta"><span>${startT} – ${endT}</span><span>· ${escapeHtml(a.category)}</span></div>
              </div>
              <div class="activity-timer ${snap.urgency}">${snap.formatted}</div>
            </div>
          </div>
        `;
      }).join('');
    }
  }

  function renderFocusOverlay() {
    const overlay = document.getElementById('focusOverlay');
    if (!overlay.classList.contains('open')) return;

    const act = getPrimaryActivity();
    if (!act) {
      overlay.className = 'focus-overlay open';
      document.getElementById('focusBadge').className = 'badge completed';
      document.getElementById('focusBadge').textContent = 'SIN PENDIENTES';
      document.getElementById('focusTitle').textContent = '¡Todas tus actividades están concluidas!';
      document.getElementById('focusTimer').textContent = '00:00:00';
      document.getElementById('focusProgress').style.width = '0%';
      document.getElementById('focusSubtitle').textContent = 'Excelente trabajo';
      return;
    }

    const snap = calculateSnapshot(act);
    const pct = Math.round(snap.remainingFraction * 100);
    overlay.className = `focus-overlay open urgency-${snap.urgency}`;
    const badge = document.getElementById('focusBadge');
    badge.className = `badge ${snap.urgency}`;
    badge.textContent = snap.badgeLabel;
    document.getElementById('focusTitle').textContent = act.title;
    document.getElementById('focusTimer').textContent = snap.formatted;
    const bar = document.getElementById('focusProgress');
    bar.className = `progress-fill ${snap.urgency}`;
    bar.style.width = `${pct}%`;
    document.getElementById('focusSubtitle').textContent = `${snap.subtitle} · ${pct}% restante`;
  }

  function renderFloatingGadget() {
    if (!pipWindow || pipWindow.closed) return;
    const root = pipWindow.document.getElementById('gadgetRoot');
    if (!root) return;

    const active = getActiveOrdered();
    const act = getPrimaryActivity();
    const next = active.length > 1 ? active[(focusIndexOffset + 1) % active.length] : null;

    if (!act) {
      root.className = 'gadget urgency-completed';
      root.innerHTML = `
        <div class="g-top"><span class="g-badge completed">SIN PENDIENTES</span></div>
        <div class="g-title">¡Todo completado!</div>
        <div class="g-timer">00:00:00</div>
      `;
      return;
    }

    const snap = calculateSnapshot(act);
    const pct = Math.round(snap.remainingFraction * 100);
    root.className = `gadget urgency-${snap.urgency}`;
    root.innerHTML = `
      <div class="g-top">
        <span class="g-badge ${snap.urgency}">${snap.badgeLabel}</span>
        <div class="g-btns">
          <button id="gBtnDone" title="Concluir">✓</button>
          <button id="gBtnNext" title="Siguiente actividad">▸</button>
        </div>
      </div>
      <div class="g-title">${escapeHtml(act.title)}</div>
      <div class="g-timer">${snap.formatted}</div>
      <div class="g-track"><div class="g-fill ${snap.urgency}" style="width:${pct}%"></div></div>
      <div class="g-next">${next ? `Siguiente: ${escapeHtml(next.title)}` : escapeHtml(snap.subtitle)}</div>
    `;

    pipWindow.document.getElementById('gBtnDone')?.addEventListener('click', () => toggleCompleted(act.id));
    pipWindow.document.getElementById('gBtnNext')?.addEventListener('click', () => {
      focusIndexOffset++;
      renderFloatingGadget();
    });
  }

  function renderSyncStatus() {
    const input = document.getElementById('inputGoogleClientId');
    if (input && document.activeElement !== input) {
      input.value = syncMeta.clientId || '';
    }
    const lastStr = syncMeta.lastSync
      ? ` · Última sync: ${new Date(syncMeta.lastSync).toLocaleTimeString('es-MX', { hour: '2-digit', minute: '2-digit' })}`
      : '';
    document.getElementById('syncStatusText').textContent = `${syncMeta.statusText}${lastStr}`;

    const connected = Boolean(googleAccessToken);
    document.getElementById('btnGoogleConnect').style.display = connected ? 'none' : 'inline-flex';
    document.getElementById('btnGoogleSyncNow').style.display = connected ? 'inline-flex' : 'none';
    document.getElementById('btnGoogleDisconnect').style.display = connected ? 'inline-flex' : 'none';
  }

  function renderAll() {
    renderHero();
    renderActivityList();
    renderCalendar();
    renderFocusOverlay();
    renderFloatingGadget();
  }

  // ---- Floating Gadget (Document Picture-in-Picture API + Popup Fallback) ----
  async function openFloatingGadget() {
    if (pipWindow && !pipWindow.closed) {
      pipWindow.focus();
      return;
    }

    const gadgetStyles = `
      * { box-sizing:border-box; margin:0; padding:0; font-family: system-ui, -apple-system, sans-serif; }
      body { background:#0b1120; color:#f8fafc; height:100vh; overflow:hidden; }
      .gadget { height:100vh; padding:14px 16px; display:flex; flex-direction:column; justify-content:space-between; border:2px solid #334155; }
      .urgency-green { background:linear-gradient(145deg,#064e3b,#0f172a); border-color:#10b981; }
      .urgency-yellow { background:linear-gradient(145deg,#78350f,#1c1917); border-color:#f59e0b; }
      .urgency-red, .urgency-overdue { background:linear-gradient(145deg,#7f1d1d,#1e1114); border-color:#ef4444; }
      .g-top { display:flex; align-items:center; justify-content:space-between; }
      .g-badge { font-size:10px; font-weight:800; padding:3px 9px; border-radius:999px; color:#fff; letter-spacing:.04em; }
      .g-badge.green { background:#10b981; }
      .g-badge.yellow { background:#d97706; }
      .g-badge.red, .g-badge.overdue { background:#dc2626; }
      .g-badge.completed { background:#64748b; }
      .g-btns { display:flex; gap:6px; }
      .g-btns button { width:26px; height:26px; border-radius:8px; border:none; background:rgba(255,255,255,.16); color:#fff; font-weight:700; cursor:pointer; }
      .g-btns button:hover { background:rgba(255,255,255,.28); }
      .g-title { font-size:15px; font-weight:700; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; margin-top:4px; }
      .g-timer { font-family:ui-monospace,Consolas,monospace; font-size:34px; font-weight:900; letter-spacing:1px; }
      .urgency-green .g-timer { color:#34d399; }
      .urgency-yellow .g-timer { color:#fbbf24; }
      .urgency-red .g-timer, .urgency-overdue .g-timer { color:#f87171; }
      .g-track { width:100%; height:8px; border-radius:999px; background:rgba(255,255,255,.15); overflow:hidden; }
      .g-fill { height:100%; border-radius:999px; transition:width .5s linear; }
      .g-fill.green { background:#10b981; }
      .g-fill.yellow { background:#f59e0b; }
      .g-fill.red, .g-fill.overdue { background:#ef4444; }
      .g-next { font-size:11px; color:#cbd5e1; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
    `;

    try {
      if ('documentPictureInPicture' in window) {
        pipWindow = await window.documentPictureInPicture.requestWindow({
          width: 340,
          height: 196
        });
      } else {
        pipWindow = window.open('', 'CronoPlanGadget', 'width=340,height=210,menubar=no,toolbar=no,location=no,status=no');
      }

      if (!pipWindow) {
        showToast('Tu navegador bloqueó la ventana emergente del gadget.');
        return;
      }

      pipWindow.document.title = 'CronoPlan · Gadget';
      const style = pipWindow.document.createElement('style');
      style.textContent = gadgetStyles;
      pipWindow.document.head.appendChild(style);
      pipWindow.document.body.innerHTML = '<div id="gadgetRoot" class="gadget"></div>';
      renderFloatingGadget();
      showToast('Gadget flotante activo (siempre visible)');
    } catch (err) {
      showToast('No se pudo abrir el gadget flotante: ' + err.message);
    }
  }

  // ---- Focus Mode + Wake Lock ----
  async function openFocusMode() {
    document.getElementById('focusOverlay').classList.add('open');
    renderFocusOverlay();
    if ('wakeLock' in navigator) {
      try {
        wakeLock = await navigator.wakeLock.request('screen');
      } catch { /* ignore */ }
    }
  }

  function closeFocusMode() {
    document.getElementById('focusOverlay').classList.remove('open');
    if (wakeLock) {
      wakeLock.release().catch(() => {});
      wakeLock = null;
    }
  }

  // ---- Activity CRUD ----
  function toggleCompleted(id) {
    const idx = activities.findIndex((a) => a.id === id);
    if (idx === -1) return;
    const item = activities[idx];
    item.isCompleted = !item.isCompleted;
    if (item.isCompleted) item.isPinnedToWidget = false;
    item.updatedAtMillis = Date.now();
    if (googleAccessToken) item.syncStatus = 'PENDING_PUSH';
    saveActivities();
    if (googleAccessToken) syncWithGoogleCalendar(true);
  }

  function togglePin(id) {
    const target = activities.find((a) => a.id === id);
    if (!target) return;
    const nextPin = !target.isPinnedToWidget;
    activities.forEach((a) => {
      a.isPinnedToWidget = a.id === id ? nextPin : false;
    });
    focusIndexOffset = 0;
    saveActivities();
    showToast(nextPin ? 'Fijada en el Gadget' : 'El Gadget mostrará la más urgente');
  }

  function openEditor(activity = null, defaultDateKey = null) {
    const now = Date.now();
    let startMs = now;
    let endMs = now + 2 * 60 * 60 * 1000;

    if (activity) {
      startMs = activity.startTimeMillis;
      endMs = activity.endTimeMillis;
    } else if (defaultDateKey) {
      const [y, m, d] = defaultDateKey.split('-').map(Number);
      startMs = new Date(y, m - 1, d, 9, 0).getTime();
      endMs = new Date(y, m - 1, d, 11, 0).getTime();
    }

    document.getElementById('editorTitle').textContent = activity ? 'Editar Actividad' : 'Nueva Actividad';
    document.getElementById('editId').value = activity ? activity.id : '';
    document.getElementById('editTitle').value = activity ? activity.title : '';
    document.getElementById('editDescription').value = activity ? activity.description : '';
    document.getElementById('editCategory').value = activity ? activity.category : 'Entrega';
    document.getElementById('editStart').value = toDateTimeLocalValue(startMs);
    document.getElementById('editEnd').value = toDateTimeLocalValue(endMs);
    document.getElementById('editPinned').checked = activity ? Boolean(activity.isPinnedToWidget) : false;
    document.getElementById('btnDeleteActivity').style.display = activity ? 'inline-flex' : 'none';
    document.getElementById('editorBackdrop').classList.add('open');
  }

  function closeEditor() {
    document.getElementById('editorBackdrop').classList.remove('open');
  }

  // ---- Google Calendar Bidirectional Sync (GIS + REST API v3) ----
  function connectGoogleCalendar() {
    const clientId = document.getElementById('inputGoogleClientId').value.trim();
    if (!clientId) {
      showToast('Primero ingresa tu Google OAuth Web Client ID.');
      return;
    }
    syncMeta.clientId = clientId;
    saveSyncMeta();

    if (!window.google || !window.google.accounts || !window.google.accounts.oauth2) {
      showToast('No se cargó Google Identity Services (revisa tu conexión a internet).');
      return;
    }

    tokenClient = window.google.accounts.oauth2.initTokenClient({
      client_id: clientId,
      scope: CALENDAR_SCOPE,
      callback: (resp) => {
        if (resp.error) {
          showToast('Error OAuth Google: ' + resp.error);
          return;
        }
        googleAccessToken = resp.access_token;
        syncMeta.statusText = 'Conectado con Google Calendar';
        saveSyncMeta();
        syncWithGoogleCalendar(false);
      }
    });
    tokenClient.requestAccessToken({ prompt: 'consent' });
  }

  async function syncWithGoogleCalendar(silent = false) {
    if (!googleAccessToken) return;
    try {
      let pushed = 0;
      let pulled = 0;

      // 1) Push local changes
      for (const act of [...activities]) {
        if (act.syncStatus === 'PENDING_DELETE') {
          if (act.googleEventId) {
            await fetch(`${CALENDAR_API}/${encodeURIComponent(act.googleEventId)}`, {
              method: 'DELETE',
              headers: { Authorization: `Bearer ${googleAccessToken}` }
            });
          }
          activities = activities.filter((x) => x.id !== act.id);
          pushed++;
        } else if (act.syncStatus === 'LOCAL_ONLY' || act.syncStatus === 'PENDING_PUSH') {
          const payload = {
            summary: act.title,
            description: `${act.description ? act.description + '\n\n' : ''}CronoPlan [${act.category}]`,
            start: { dateTime: new Date(act.startTimeMillis).toISOString() },
            end: { dateTime: new Date(act.endTimeMillis).toISOString() }
          };
          if (!act.googleEventId) {
            const res = await fetch(CALENDAR_API, {
              method: 'POST',
              headers: {
                Authorization: `Bearer ${googleAccessToken}`,
                'Content-Type': 'application/json'
              },
              body: JSON.stringify(payload)
            });
            if (res.ok) {
              const created = await res.json();
              act.googleEventId = created.id;
              act.syncStatus = 'SYNCED';
              pushed++;
            }
          } else {
            const res = await fetch(`${CALENDAR_API}/${encodeURIComponent(act.googleEventId)}`, {
              method: 'PATCH',
              headers: {
                Authorization: `Bearer ${googleAccessToken}`,
                'Content-Type': 'application/json'
              },
              body: JSON.stringify(payload)
            });
            if (res.ok) {
              act.syncStatus = 'SYNCED';
              pushed++;
            }
          }
        }
      }

      // 2) Pull remote events
      const now = Date.now();
      const timeMin = encodeURIComponent(new Date(now - 7 * 86400000).toISOString());
      const timeMax = encodeURIComponent(new Date(now + 60 * 86400000).toISOString());
      const res = await fetch(
        `${CALENDAR_API}?singleEvents=true&orderBy=startTime&timeMin=${timeMin}&timeMax=${timeMax}&maxResults=100`,
        { headers: { Authorization: `Bearer ${googleAccessToken}` } }
      );
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const data = await res.json();

      for (const item of data.items || []) {
        if (!item.id || item.status === 'cancelled') continue;
        const startRaw = item.start?.dateTime || item.start?.date;
        const endRaw = item.end?.dateTime || item.end?.date;
        if (!startRaw) continue;

        const startMs = new Date(startRaw).getTime();
        const endMs = endRaw ? new Date(endRaw).getTime() : startMs + 3600000;
        const updatedMs = item.updated ? new Date(item.updated).getTime() : now;

        const existing = activities.find((a) => a.googleEventId === item.id);
        if (!existing) {
          activities.push({
            id: 'gcal-' + item.id,
            googleEventId: item.id,
            title: item.summary || 'Evento sin título',
            description: item.description || '',
            category: 'Reunión',
            startTimeMillis: startMs,
            endTimeMillis: Math.max(startMs + 60000, endMs),
            isCompleted: false,
            isPinnedToWidget: false,
            syncStatus: 'SYNCED',
            updatedAtMillis: updatedMs
          });
          pulled++;
        } else if (updatedMs > existing.updatedAtMillis) {
          existing.title = item.summary || existing.title;
          existing.description = item.description || '';
          existing.startTimeMillis = startMs;
          existing.endTimeMillis = Math.max(startMs + 60000, endMs);
          existing.updatedAtMillis = updatedMs;
          existing.syncStatus = 'SYNCED';
          pulled++;
        }
      }

      syncMeta.lastSync = Date.now();
      syncMeta.statusText = `Sincronizado (${pushed} subidos, ${pulled} descargados)`;
      saveSyncMeta();
      saveActivities();
      if (!silent) showToast(syncMeta.statusText);
    } catch (err) {
      syncMeta.statusText = 'Error de sincronización: ' + err.message;
      saveSyncMeta();
      if (!silent) showToast(syncMeta.statusText);
    }
  }

  function exportIcs() {
    const toIcsDate = (ms) => new Date(ms).toISOString().replace(/[-:]/g, '').split('.')[0] + 'Z';
    const lines = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//CronoPlan//ES'];
    for (const a of activities) {
      if (a.syncStatus === 'PENDING_DELETE') continue;
      lines.push(
        'BEGIN:VEVENT',
        `UID:${a.id}@cronoplan`,
        `DTSTART:${toIcsDate(a.startTimeMillis)}`,
        `DTEND:${toIcsDate(a.endTimeMillis)}`,
        `SUMMARY:${a.title.replace(/\n/g, ' ')}`,
        `DESCRIPTION:${(a.description || '').replace(/\n/g, ' ')}`,
        'END:VEVENT'
      );
    }
    lines.push('END:VCALENDAR');
    const blob = new Blob([lines.join('\r\n')], { type: 'text/calendar;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'cronoplan-calendario.ics';
    link.click();
    URL.revokeObjectURL(url);
    showToast('Calendario .ics exportado');
  }

  function escapeHtml(str) {
    return String(str || '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  }

  // ---- Event Wiring ----
  function wireEvents() {
    window.__openNew = () => openEditor();

    // Tabs
    document.querySelectorAll('.tab-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        document.querySelectorAll('.tab-btn').forEach((b) => b.classList.remove('active'));
        document.querySelectorAll('.view-panel').forEach((p) => p.classList.remove('active'));
        btn.classList.add('active');
        document.getElementById('tab-' + btn.dataset.tab).classList.add('active');
        renderAll();
      });
    });

    // Filters
    document.querySelectorAll('#filterRow .chip').forEach((chip) => {
      chip.addEventListener('click', () => {
        document.querySelectorAll('#filterRow .chip').forEach((c) => c.classList.remove('active'));
        chip.classList.add('active');
        currentFilter = chip.dataset.filter;
        renderActivityList();
      });
    });

    // Delegated clicks for activity actions
    document.body.addEventListener('click', (e) => {
      const target = e.target.closest('[data-action]');
      if (!target) return;
      const action = target.dataset.action;
      const id = target.dataset.id;
      if (action === 'complete') toggleCompleted(id);
      if (action === 'pin') togglePin(id);
      if (action === 'edit') {
        const act = activities.find((a) => a.id === id);
        if (act) openEditor(act);
      }
    });

    // Calendar navigation & day selection
    document.getElementById('btnPrevMonth').addEventListener('click', () => {
      currentCalDate = new Date(currentCalDate.getFullYear(), currentCalDate.getMonth() - 1, 1);
      renderCalendar();
    });
    document.getElementById('btnNextMonth').addEventListener('click', () => {
      currentCalDate = new Date(currentCalDate.getFullYear(), currentCalDate.getMonth() + 1, 1);
      renderCalendar();
    });
    document.getElementById('calGrid').addEventListener('click', (e) => {
      const btn = e.target.closest('[data-date]');
      if (!btn) return;
      selectedDateStr = btn.dataset.date;
      renderCalendar();
    });
    document.getElementById('btnAddOnSelectedDay').addEventListener('click', () => openEditor(null, selectedDateStr));

    // Topbar & Gadget buttons
    document.getElementById('btnNewActivity').addEventListener('click', () => openEditor());
    document.getElementById('btnFloatingGadget').addEventListener('click', openFloatingGadget);
    document.getElementById('btnSettingsOpenGadget').addEventListener('click', openFloatingGadget);
    document.getElementById('btnFocusMode').addEventListener('click', openFocusMode);
    document.getElementById('btnSettingsFocusMode').addEventListener('click', openFocusMode);
    document.getElementById('btnCloseFocus').addEventListener('click', closeFocusMode);
    document.getElementById('btnFocusComplete').addEventListener('click', () => {
      const act = getPrimaryActivity();
      if (act) toggleCompleted(act.id);
    });
    document.getElementById('btnFocusNext').addEventListener('click', () => {
      focusIndexOffset++;
      renderFocusOverlay();
    });

    // Editor form
    document.getElementById('btnCancelEditor').addEventListener('click', closeEditor);
    document.getElementById('editorBackdrop').addEventListener('click', (e) => {
      if (e.target.id === 'editorBackdrop') closeEditor();
    });

    document.querySelectorAll('.preset-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        const mins = Number(btn.dataset.mins);
        const now = Date.now();
        document.getElementById('editStart').value = toDateTimeLocalValue(now);
        document.getElementById('editEnd').value = toDateTimeLocalValue(now + mins * 60000);
      });
    });

    document.getElementById('editorForm').addEventListener('submit', (e) => {
      e.preventDefault();
      const id = document.getElementById('editId').value;
      const title = document.getElementById('editTitle').value.trim();
      if (!title) return;
      const description = document.getElementById('editDescription').value.trim();
      const category = document.getElementById('editCategory').value;
      const startMs = new Date(document.getElementById('editStart').value).getTime();
      const endMs = Math.max(startMs + 60000, new Date(document.getElementById('editEnd').value).getTime());
      const pinned = document.getElementById('editPinned').checked;

      if (pinned) activities.forEach((a) => { a.isPinnedToWidget = false; });

      if (id) {
        const existing = activities.find((a) => a.id === id);
        if (existing) {
          existing.title = title;
          existing.description = description;
          existing.category = category;
          existing.startTimeMillis = startMs;
          existing.endTimeMillis = endMs;
          existing.isPinnedToWidget = pinned;
          existing.updatedAtMillis = Date.now();
          if (googleAccessToken) existing.syncStatus = 'PENDING_PUSH';
        }
      } else {
        activities.push({
          id: 'act-' + Date.now(),
          googleEventId: null,
          title,
          description,
          category,
          startTimeMillis: startMs,
          endTimeMillis: endMs,
          isCompleted: false,
          isPinnedToWidget: pinned,
          syncStatus: googleAccessToken ? 'PENDING_PUSH' : 'LOCAL_ONLY',
          updatedAtMillis: Date.now()
        });
      }

      closeEditor();
      saveActivities();
      showToast('Actividad guardada');
      if (googleAccessToken) syncWithGoogleCalendar(true);
    });

    document.getElementById('btnDeleteActivity').addEventListener('click', () => {
      const id = document.getElementById('editId').value;
      const existing = activities.find((a) => a.id === id);
      if (!existing) return;
      if (existing.googleEventId && googleAccessToken) {
        existing.syncStatus = 'PENDING_DELETE';
        existing.isPinnedToWidget = false;
      } else {
        activities = activities.filter((a) => a.id !== id);
      }
      closeEditor();
      saveActivities();
      showToast('Actividad eliminada');
      if (googleAccessToken) syncWithGoogleCalendar(true);
    });

    // Settings
    document.getElementById('btnSaveClientId').addEventListener('click', () => {
      syncMeta.clientId = document.getElementById('inputGoogleClientId').value.trim();
      saveSyncMeta();
      showToast('Client ID guardado');
    });
    document.getElementById('btnGoogleConnect').addEventListener('click', connectGoogleCalendar);
    document.getElementById('btnGoogleSyncNow').addEventListener('click', () => syncWithGoogleCalendar(false));
    document.getElementById('btnGoogleDisconnect').addEventListener('click', () => {
      googleAccessToken = null;
      syncMeta.statusText = 'Desconectado — modo local activo';
      saveSyncMeta();
      showToast('Cuenta de Google desconectada');
    });
    document.getElementById('btnExportIcs').addEventListener('click', exportIcs);
    document.getElementById('btnResetSamples').addEventListener('click', () => {
      activities = createSampleActivities();
      saveActivities();
      showToast('Actividades de ejemplo restauradas');
    });

    // PWA Install prompt
    window.addEventListener('beforeinstallprompt', (e) => {
      e.preventDefault();
      deferredInstallPrompt = e;
      document.getElementById('btnInstallPwa').style.display = 'inline-flex';
    });
    document.getElementById('btnInstallPwa').addEventListener('click', async () => {
      if (!deferredInstallPrompt) return;
      deferredInstallPrompt.prompt();
      await deferredInstallPrompt.userChoice;
      deferredInstallPrompt = null;
      document.getElementById('btnInstallPwa').style.display = 'none';
    });
  }

  // ---- Init ----
  activities = loadActivities();
  wireEvents();
  renderSyncStatus();
  renderAll();

  // Live 1-second psychological countdown ticker
  setInterval(() => {
    renderHero();
    renderActivityList();
    renderFocusOverlay();
    renderFloatingGadget();
  }, 1000);

  // Register Service Worker for PWA
  if ('serviceWorker' in navigator) {
    navigator.serviceWorker.register('./sw.js').catch(() => {});
  }
})();
