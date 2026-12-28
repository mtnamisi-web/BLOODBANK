/* BLOODY ONLINE — shared real-time client (WebSocket + SSE fallback + polling backstop).
   Loaded before app.js / inline page scripts. Exposes window.BBRealtime. */
(function () {
  'use strict';
  const STORAGE_FACILITY = 'bb.facilityId';
  const STORAGE_SOUND = 'bb.sound';
  const handlers = {};
  let config = null;
  let ws = null, sse = null, pollTimer = null, pingTimer = null, retryTimer = null;
  let mode = 'connecting', connected = false, latency = null, lastEventAt = null;
  let retryDelay = 1500, wsFailures = 0, forcedFallback = false, facilityId = null;
  let audioContext = null;

  function getSession() {
    try { return JSON.parse(localStorage.getItem('bb') || 'null'); } catch (_) { return null; }
  }
  function soundOn() {
    return localStorage.getItem(STORAGE_SOUND) !== 'off';
  }
  function setSoundOn(on) {
    localStorage.setItem(STORAGE_SOUND, on ? 'on' : 'off');
    emit('soundChange', { enabled: on });
  }
  function getFacility() {
    const saved = localStorage.getItem(STORAGE_FACILITY);
    return saved === null || saved === '' ? null : saved;
  }
  function setFacility(id, reconnect) {
    facilityId = id === null || id === undefined || id === '' ? null : String(id);
    localStorage.setItem(STORAGE_FACILITY, facilityId || '');
    emit('facilityChange', { facilityId: facilityId });
    if (reconnect !== false) reconnectTransport();
  }
  function emit(type, payload) {
    (handlers[type] || []).forEach(fn => { try { fn(payload); } catch (e) { console.error('[BBRealtime handler]', type, e); } });
    (handlers['*'] || []).forEach(fn => { try { fn({ type, data: payload }); } catch (e) { console.error('[BBRealtime handler]', e); } });
  }
  function on(type, fn) {
    (handlers[type] = handlers[type] || []).push(fn);
    return () => { handlers[type] = (handlers[type] || []).filter(x => x !== fn); };
  }
  function handleMessage(raw) {
    let m;
    try { m = typeof raw === 'string' ? JSON.parse(raw) : raw; } catch (_) { return; }
    if (!m || !m.type) return;
    lastEventAt = Date.now();
    if (m.type === 'pong' && m.t) {
      latency = Math.max(0, Date.now() - Number(m.t));
      emit('latency', { ms: latency, mode });
      return;
    }
    if (m.type === 'connected' || m.type === 'subscribed') {
      emit('status', { connected: true, mode, latency, facilityId });
    }
    emit(m.type, m);
    emit('event', m);
  }
  function status() {
    return { connected, mode, latency, facilityId, config, lastEventAt, sound: soundOn() };
  }
  function queryString(extra) {
    const session = getSession();
    const p = new URLSearchParams();
    if (session && session.token) p.set('token', session.token);
    if (facilityId) p.set('facilityId', facilityId);
    if (extra) Object.entries(extra).forEach(([k, v]) => v != null && p.set(k, v));
    const q = p.toString();
    return q ? (extra && extra._amp ? '&' + q : '?' + q) : '';
  }
  function closeTransports() {
    if (ws) { try { ws.onclose = null; ws.onerror = null; ws.close(); } catch (_) {} ws = null; }
    if (sse) { try { sse.close(); } catch (_) {} sse = null; }
    clearInterval(pingTimer); pingTimer = null;
  }
  function setConnected(value, nextMode) {
    connected = value;
    mode = nextMode;
    emit('status', { connected, mode, latency, facilityId });
  }
  function startWebSocket() {
    if (!config || !config.wsUrl) return false;
    const session = getSession();
    const p = new URLSearchParams();
    if (session && session.token) p.set('token', session.token);
    if (facilityId) p.set('facilityId', facilityId);
    const url = config.wsUrl + (p.toString() ? '?' + p.toString() : '');
    let socket;
    try { socket = new WebSocket(url); } catch (_) { return false; }
    ws = socket;
    setConnected(false, 'connecting');
    const openedAt = Date.now();
    socket.onopen = () => {
      if (ws !== socket) return;
      wsFailures = 0; retryDelay = 1500;
      setConnected(true, 'websocket');
      if (session && session.token) {
        try { socket.send(JSON.stringify({ type: 'subscribe', facilityId: facilityId || 'all', token: session.token })); } catch (_) {}
      }
      pingTimer = setInterval(() => {
        if (socket.readyState === 1) {
          try { socket.send(JSON.stringify({ type: 'ping', t: Date.now() })); } catch (_) {}
        }
      }, 10000);
    };
    socket.onmessage = ev => handleMessage(ev.data);
    socket.onerror = () => { try { socket.close(); } catch (_) {} };
    socket.onclose = () => {
      if (ws !== socket) return;
      ws = null;
      clearInterval(pingTimer); pingTimer = null;
      const aliveMs = Date.now() - openedAt;
      wsFailures++;
      // Serveo/Vercel may reject WebSocket upgrades; fall back quickly after 2 failures.
      if (wsFailures >= 2 || aliveMs < 4000) forcedFallback = true;
      if (forcedFallback) startSSE(); else scheduleReconnect();
    };
    return true;
  }
  function startSSE() {
    if (!config || !config.sseUrl) return scheduleReconnect();
    closeTransports();
    const p = new URLSearchParams();
    const session = getSession();
    if (session && session.token) p.set('token', session.token);
    if (facilityId) p.set('facilityId', facilityId);
    const url = config.sseUrl + (p.toString() ? '?' + p.toString() : '');
    let source;
    try { source = new EventSource(url); } catch (_) { return scheduleReconnect(); }
    sse = source;
    setConnected(false, 'sse-connecting');
    source.onopen = () => {
      if (sse !== source) return;
      retryDelay = 1500;
      setConnected(true, 'sse');
    };
    source.onmessage = ev => handleMessage(ev.data);
    source.onerror = () => {
      if (sse !== source) return;
      source.close(); sse = null;
      setConnected(false, 'reconnecting');
      scheduleReconnect();
    };
  }
  function scheduleReconnect() {
    clearTimeout(retryTimer);
    setConnected(false, 'reconnecting');
    retryTimer = setTimeout(() => {
      if (forcedFallback) startSSE(); else startWebSocket();
    }, retryDelay);
    retryDelay = Math.min(15000, Math.round(retryDelay * 1.6));
  }
  function reconnectTransport() {
    closeTransports();
    clearTimeout(retryTimer);
    if (forcedFallback) startSSE(); else startWebSocket();
  }
  async function loadConfig() {
    const response = await fetch('/api/public/config', { cache: 'no-store' });
    if (!response.ok) throw new Error('Cannot reach real-time config (' + response.status + ')');
    config = await response.json();
    emit('config', config);
    return config;
  }
  function startPolling() {
    clearInterval(pollTimer);
    pollTimer = setInterval(() => {
      if (!connected || lastEventAt && Date.now() - lastEventAt > 45000) emit('poll', { at: Date.now() });
    }, 20000);
  }
  async function start() {
    facilityId = getFacility();
    try { await loadConfig(); } catch (e) {
      console.warn('[BBRealtime] config discovery failed:', e.message);
      scheduleReconnect();
      startPolling();
      return null;
    }
    startWebSocket();
    startPolling();
    return config;
  }

  // Audible alarm for critical/emergency events (browser requires a user gesture first).
  function unlockAudio() {
    try {
      const Ctx = window.AudioContext || window.webkitAudioContext;
      if (!Ctx) return;
      if (!audioContext) audioContext = new Ctx();
      if (audioContext.state === 'suspended') audioContext.resume();
    } catch (_) {}
  }
  function alarm(level) {
    if (!soundOn()) return;
    unlockAudio();
    if (!audioContext) return;
    const critical = String(level || '').toLowerCase() === 'critical';
    const now = audioContext.currentTime;
    const count = critical ? 3 : 2;
    for (let i = 0; i < count; i++) {
      const osc = audioContext.createOscillator();
      const gain = audioContext.createGain();
      osc.type = critical ? 'sawtooth' : 'sine';
      osc.frequency.setValueAtTime(critical ? 880 : 660, now + i * 0.26);
      osc.frequency.exponentialRampToValueAtTime(critical ? 440 : 520, now + i * 0.26 + 0.2);
      gain.gain.setValueAtTime(0.0001, now + i * 0.26);
      gain.gain.exponentialRampToValueAtTime(0.18, now + i * 0.26 + 0.02);
      gain.gain.exponentialRampToValueAtTime(0.0001, now + i * 0.26 + 0.22);
      osc.connect(gain); gain.connect(audioContext.destination);
      osc.start(now + i * 0.26); osc.stop(now + i * 0.26 + 0.23);
    }
  }

  // Toast stack (independent of page-local toast helpers).
  function notify(text, level) {
    let stack = document.getElementById('bb-toast-stack');
    if (!stack) {
      stack = document.createElement('div');
      stack.id = 'bb-toast-stack';
      stack.style.cssText = 'position:fixed;top:14px;right:14px;z-index:9999;display:flex;flex-direction:column;gap:8px;max-width:min(360px,calc(100vw - 28px))';
      document.body.appendChild(stack);
    }
    const el = document.createElement('div');
    const critical = level === 'critical';
    el.style.cssText = 'background:' + (critical ? '#991b1b' : '#1f2937') + ';color:#fff;padding:12px 15px;border-radius:12px;box-shadow:0 10px 30px rgba(0,0,0,.28);font:600 14px/1.4 system-ui,sans-serif;border-left:4px solid ' + (critical ? '#fca5a5' : '#f87171') + ';animation:bbSlide .25s ease';
    el.innerHTML = '<strong>' + (critical ? '🚨 ' : '● ') + '</strong>' + String(text).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
    stack.appendChild(el);
    setTimeout(() => el.remove(), critical ? 9000 : 5500);
    while (stack.children.length > 5) stack.firstChild.remove();
  }

  // Facility selector + live indicator + sound toggle injected into any header.
  function decorateHeader() {
    const host = document.getElementById('site-header') || document.querySelector('nav');
    if (!host || document.getElementById('bb-live-pill')) return;
    const pill = document.createElement('div');
    pill.id = 'bb-live-pill';
    pill.style.cssText = 'display:flex;align-items:center;gap:8px;flex-wrap:wrap;font-size:12px;font-weight:700';
    pill.innerHTML =
      '<span id="bb-live" title="Real-time connection" style="display:inline-flex;align-items:center;gap:6px;padding:4px 9px;border-radius:999px;background:#f3f4f6;color:#4b5563">' +
        '<i style="width:8px;height:8px;border-radius:50%;background:#9ca3af"></i><span id="bb-live-text">Connecting</span></span>' +
      '<select id="bb-facility" aria-label="Select facility" title="Facility" style="padding:4px 8px;border:1px solid #e5b4b9;border-radius:8px;background:#fff;font-size:12px;max-width:210px"></select>' +
      '<button id="bb-sound" type="button" title="Toggle alert sound" style="padding:4px 9px;border:1px solid #e5b4b9;border-radius:8px;background:#fff;color:#7f1d1d;font-size:12px;cursor:pointer">🔔</button>';
    if (host.classList.contains('site-nav')) host.appendChild(pill);
    else host.appendChild(pill);
    const select = document.getElementById('bb-facility');
    const soundBtn = document.getElementById('bb-sound');
    function refreshSound() { soundBtn.textContent = soundOn() ? '🔔' : '🔕'; soundBtn.title = soundOn() ? 'Alert sound ON' : 'Alert sound OFF'; }
    refreshSound();
    soundBtn.addEventListener('click', () => { unlockAudio(); setSoundOn(!soundOn()); refreshSound(); });
    select.addEventListener('change', () => setFacility(select.value || null));
    renderFacilities(config && config.facilities);
  }
  function renderFacilities(list) {
    const select = document.getElementById('bb-facility');
    if (!select) return;
    const facilities = Array.isArray(list) ? list : [];
    select.replaceChildren(new Option('All facilities', ''));
    facilities.forEach(f => select.appendChild(new Option(f.name, String(f.id))));
    select.value = facilityId || '';
    if (facilities.length && !select.value) select.value = String(facilities[0].id);
  }
  function updateLiveIndicator(info) {
    const el = document.getElementById('bb-live');
    const text = document.getElementById('bb-live-text');
    if (!el || !text) return;
    const on = !!info.connected;
    el.style.background = on ? '#dcfce7' : '#f3f4f6';
    el.style.color = on ? '#166534' : '#4b5563';
    el.querySelector('i').style.background = on ? '#16a34a' : '#f59e0b';
    text.textContent = on
      ? (info.mode === 'sse' ? 'Live · SSE' : 'Live · WS') + (info.latency != null ? ' ' + info.latency + 'ms' : '')
      : 'Reconnecting';
  }
  function qrDataUrl(text) {
    if (!window.qrcode) return null;
    try {
      const qr = window.qrcode(0, 'M');
      qr.addData(String(text));
      qr.make();
      return qr.createDataURL(5, 2);
    } catch (_) { return null; }
  }
  function qrSvg(text) {
    if (!window.qrcode) return '';
    try {
      const qr = window.qrcode(0, 'M');
      qr.addData(String(text));
      qr.make();
      return qr.createSvgTag({ scalable: true, margin: 2, cellSize: 4 });
    } catch (_) { return ''; }
  }

  on('config', c => renderFacilities(c.facilities));
  on('status', updateLiveIndicator);
  on('latency', updateLiveIndicator);
  on('event', m => {
    if (m.type === 'alert' || m.type === 'publicAlert') {
      if (m.sound || m.level === 'critical') alarm(m.level);
      if (m.title || m.message) notify((m.title ? m.title + ' — ' : '') + (m.message || ''), m.level);
    }
  });

  document.addEventListener('pointerdown', unlockAudio, { once: true });
  document.addEventListener('keydown', unlockAudio, { once: true });

  window.BBRealtime = {
    start, on, emit, status, getConfig: () => config, setFacility, getFacility,
    setSoundOn, soundOn, alarm, unlockAudio, notify, reconnect: reconnectTransport,
    decorateHeader, renderFacilities, qrSvg, qrDataUrl
  };
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', decorateHeader);
  else decorateHeader();
})();
