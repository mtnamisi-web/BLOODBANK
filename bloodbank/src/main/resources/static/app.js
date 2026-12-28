const GROUPS = ['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'];
const COMPONENTS = ['Whole Blood', 'Red Blood Cells', 'Plasma', 'Platelets'];
const $ = (selector, root = document) => root.querySelector(selector);
const page = document.body.dataset.page;
let session = JSON.parse(localStorage.getItem('bb') || 'null');
let selectedGroup = null;
let socketRetry = null;
let liveOverview = null;
let lastAlertKey = '';
let qrStream = null;

const escapeHtml = value => String(value ?? '').replace(/[&<>"]/g, char => ({
  '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;'
}[char]));

function withFacility(url) {
  if (window.BBRealtime) {
    const fid = window.BBRealtime.getFacility();
    if (fid && !/[?&]facilityId=/.test(url)) return url + (url.includes('?') ? '&' : '?') + 'facilityId=' + encodeURIComponent(fid);
  }
  return url;
}

async function api(method, url, body) {
  const response = await fetch(withFacility(url), {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(session ? { Authorization: `Bearer ${session.token}` } : {})
    },
    body: body ? JSON.stringify(body) : undefined
  });
  const text = await response.text();
  let data = {};
  if (text) {
    try { data = JSON.parse(text); }
    catch { data = { error: text }; }
  }
  if (!response.ok) throw new Error(data.error || `Request failed (${response.status}).`);
  return data;
}

function formValues(form) {
  return Object.fromEntries([...new FormData(form)].filter(([, value]) => value !== ''));
}

function showMessage(selector, text, success = false) {
  const element = $(selector);
  if (!element) return;
  element.textContent = text;
  element.className = `msg ${success ? 'good' : 'err'}`;
}

function toast(text) {
  let element = $('#toast');
  if (!element) {
    element = document.createElement('div');
    element.id = 'toast';
    element.setAttribute('role', 'status');
    document.body.append(element);
  }
  element.textContent = text;
  element.style.display = 'block';
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => { element.style.display = 'none'; }, 6000);
}

function initializeHeader() {
  const host = $('#site-header');
  if (!host) return;
  host.innerHTML = `
    <nav class="site-nav" aria-label="Main navigation">
      <a class="brand" href="/">BLOODY ONLINE BLOOD BANK</a>
      <button class="menu-toggle" id="menuToggle" type="button" aria-expanded="false" aria-controls="navLinks">Menu</button>
      <div class="nav-links" id="navLinks">
        <a href="/" data-page-link="home">Home</a>
        <a href="/inventory.html" data-page-link="inventory">Live inventory</a>
        <a href="/drives.html" data-page-link="drives">Blood drives</a>
        <a href="/board.html" data-page-link="board">Live board</a>
        <a href="/about.html" data-page-link="about">How it works</a>
        <a href="/user.html" data-page-link="user" data-signed-in-link>My dashboard</a>
        <a href="/donor.html" data-role-link="donor">Donor</a>
        <a href="/hospital.html" data-role-link="hospital">Hospital</a>
        <a href="/hospital.html" data-role-link="doctor">Doctor</a>
        <a href="/admin.html" data-role-link="admin">Admin</a>
        <a href="/account.html" data-page-link="account">Account</a>
      </div>
      <div class="nav-user">
        <span id="who"></span>
        <button id="signOut" class="small hide" type="button">Sign out</button>
      </div>
    </nav>`;

  const currentPage = document.body.dataset.page;
  document.querySelectorAll('[data-page-link]').forEach(link => {
    if (link.dataset.pageLink === currentPage) link.classList.add('active');
  });
  document.querySelectorAll('[data-role-link]').forEach(link => {
    const role = link.dataset.roleLink;
    link.hidden = !session || (session.role !== role && session.role !== 'admin');
  });
  document.querySelectorAll('[data-signed-in-link]').forEach(link => {
    link.hidden = !session;
  });
  $('#who').textContent = session ? `Signed in: ${session.name}` : 'Not signed in';
  $('#signOut').classList.toggle('hide', !session);
  $('#signOut').addEventListener('click', () => {
    session = null;
    localStorage.removeItem('bb');
    window.location.href = '/';
  });
  $('#menuToggle').addEventListener('click', event => {
    const links = $('#navLinks');
    const open = links.classList.toggle('open');
    event.currentTarget.setAttribute('aria-expanded', String(open));
  });
}

function populateSelects() {
  document.querySelectorAll('.gsel').forEach(select => {
    select.replaceChildren(...GROUPS.map(group => new Option(group, group)));
  });
  document.querySelectorAll('.comp').forEach(select => {
    select.replaceChildren(...COMPONENTS.map(component => new Option(component, component)));
  });
}

function requireRole(role) {
  const allowed = session && (session.role === role || (role === 'hospital' && session.role === 'doctor') || session.role === 'admin');
  const protectedContent = $('#protectedContent');
  const denied = $('#accessDenied');
  if (allowed) return true;
  if (protectedContent) protectedContent.classList.add('hide');
  if (denied) denied.classList.remove('hide');
  return false;
}

function stockMarkup(summary) {
  return GROUPS.map(group => {
    const count = Number(summary[group] || 0);
    return `<div class="stock-chip"><span>${escapeHtml(group)}</span><strong>${count}</strong><span>${count === 1 ? 'unit' : 'units'}</span></div>`;
  }).join('');
}

async function loadHomeSummary() {
  const target = $('#homeStockSummary');
  if (!target) return;
  try {
    const summary = await api('GET', '/api/inventory/summary');
    target.innerHTML = stockMarkup(summary);
    const total = Object.values(summary).reduce((sum, count) => sum + Number(count || 0), 0);
    const totalElement = $('#totalUnits');
    if (totalElement) totalElement.textContent = String(total);
  } catch (error) {
    target.innerHTML = `<p class="notice">${escapeHtml(error.message)}</p>`;
  }
}

function bloodTank(group, count) {
  const percent = count ? Math.max(6, Math.min(100, count / 20 * 100)) : 0;
  const warning = count <= 3
    ? `<span class="badge ${count ? 'pulse' : ''}">${count ? 'Low stock' : 'Out of stock'}</span>`
    : '';
  return `<button class="tcard ${selectedGroup === group ? 'sel' : ''}" data-group="${escapeHtml(group)}" aria-pressed="${selectedGroup === group}">
    <div class="thead"><b>${escapeHtml(group)}</b>${warning}</div>
    <div class="blood-tank"><div class="blood-liquid" style="--h:${percent}%"></div></div>
    <div class="units"><b>${count}</b> ${count === 1 ? 'unit' : 'units'} available</div>
  </button>`;
}

async function loadInventory() {
  const tanks = $('#tanks');
  if (!tanks) return;
  try {
    const summary = await api('GET', '/api/inventory/summary');
    tanks.innerHTML = GROUPS.map(group => bloodTank(group, Number(summary[group] || 0))).join('');
    tanks.querySelectorAll('[data-group]').forEach(button => {
      button.addEventListener('click', () => {
        selectedGroup = button.dataset.group;
        loadInventory();
        searchInventory(selectedGroup);
      });
    });
  } catch (error) {
    tanks.innerHTML = `<p class="notice">${escapeHtml(error.message)}</p>`;
  }
}

async function searchInventory(group) {
  const result = $('#result');
  if (!result) return;
  try {
    const data = await api('GET', `/api/inventory/search?blood_group=${encodeURIComponent(group)}`);
    const available = Object.entries(data.available || {});
    result.innerHTML = `<strong>Compatible with ${escapeHtml(group)}:</strong> ${escapeHtml((data.compatibleGroups || []).join(', '))}`
      + (available.length
        ? available.map(([component, count]) => `<div class="stock"><span>${escapeHtml(component)}</span><b>${Number(count)} ${Number(count) === 1 ? 'unit' : 'units'}</b></div>`).join('')
        : '<div class="notice" style="margin-top:12px">No compatible units are currently listed. Hospitals can submit a request after signing in.</div>');
  } catch (error) {
    result.innerHTML = `<p class="notice">${escapeHtml(error.message)}</p>`;
  }
}

function driveMarkup(drive) {
  const time = value => escapeHtml(String(value || '').slice(0, 5));
  return `<article class="drive">
    <div class="banner"><b>${escapeHtml(drive.title)}</b>
      <div>${escapeHtml(drive.driveDate)} · ${time(drive.startTime)}–${time(drive.endTime)}</div>
    </div>
    <div class="details">${escapeHtml(drive.venueAddress)}${drive.city ? `, ${escapeHtml(drive.city)}` : ''}
      ${drive.contactPhone ? `<br>Contact: ${escapeHtml(drive.contactPhone)}` : ''}
    </div>
  </article>`;
}

async function loadDrives(selector) {
  const container = $(selector);
  if (!container) return;
  try {
    const drives = await api('GET', '/api/drives');
    container.innerHTML = drives.length
      ? drives.map(driveMarkup).join('')
      : '<p class="sub">No upcoming drives are listed yet. Please check back later.</p>';
  } catch (error) {
    container.innerHTML = `<p class="notice">${escapeHtml(error.message)}</p>`;
  }
}

function renderTable(rows, columns, actions) {
  if (!rows || !rows.length) return '<p class="sub">Nothing here yet.</p>';
  return `<div class="table-wrap"><table><thead><tr>${columns.map(column => `<th>${column.label}</th>`).join('')}${actions ? '<th>Actions</th>' : ''}</tr></thead>
    <tbody>${rows.map(row => `<tr>${columns.map(column => `<td>${column.render ? column.render(row[column.key], row) : escapeHtml(row[column.key])}</td>`).join('')}
      ${actions ? `<td><div class="table-actions">${actions(row)}</div></td>` : ''}</tr>`).join('')}</tbody></table></div>`;
}

function dateTime(value) {
  return escapeHtml(String(value || '').replace('T', ' ').slice(0, 16));
}

function routeForRole(role) {
  if (role === 'admin') return '/admin.html';
  if (role === 'hospital' || role === 'doctor') return '/hospital.html';
  return '/user.html';
}

function initializeUserDashboard() {
  const protectedContent = $('#protectedContent');
  const denied = $('#accessDenied');
  if (!session) {
    if (protectedContent) protectedContent.classList.add('hide');
    if (denied) denied.classList.remove('hide');
    return;
  }

  const welcome = $('#dashboardWelcome');
  if (welcome) welcome.textContent = `Welcome, ${session.name}`;

  const dashboardLinks = $('#dashboardLinks');
  if (dashboardLinks) {
    const cards = session.role === 'admin'
      ? [
          ['Admin dashboard', 'Manage inventory, requests, appointments, and drives.', '/admin.html'],
          ['View live inventory', 'Check the stock currently recorded in the system.', '/inventory.html'],
          ['Find blood drives', 'See upcoming donation drives.', '/drives.html']
        ]
      : session.role === 'hospital' || session.role === 'doctor'
      ? [
          ['Submit a blood request', 'Request a blood component and track its status.', '/hospital.html'],
          ['View live inventory', 'Check the stock currently recorded in the system.', '/inventory.html'],
          ['Find blood drives', 'See upcoming donation drives.', '/drives.html']
        ]
      : [
          ['Book a donation', 'Request an appointment at a donation centre.', '/donor.html'],
          ['View live inventory', 'Check the stock currently recorded in the system.', '/inventory.html'],
          ['Find blood drives', 'See upcoming donation drives.', '/drives.html']
        ];
    dashboardLinks.innerHTML = cards.map(([title, description, href]) => `
      <article class="card feature-card">
        <h2>${escapeHtml(title)}</h2>
        <p>${escapeHtml(description)}</p>
        <p><a class="button" href="${href}">Open</a></p>
      </article>`).join('');
  }

  const donorAppointments = $('#donorAppointments');
  if (donorAppointments) donorAppointments.classList.toggle('hide', session.role !== 'donor');
  const hospitalRequests = $('#hospitalRequests');
  if (hospitalRequests) hospitalRequests.classList.toggle('hide', session.role !== 'hospital' && session.role !== 'doctor');
  if (session.role === 'donor') loadAppointments();
  if (session.role === 'hospital' || session.role === 'doctor') loadRequests();
}

function initializeAccount() {
  const login = $('#login');
  const register = $('#register');
  const accountInfo = $('#accountInfo');
  if (session && accountInfo) {
    accountInfo.innerHTML = `<p>You are signed in as <strong>${escapeHtml(session.name)}</strong> (${escapeHtml(session.role)}).</p>
      <a class="button primary" href="${routeForRole(session.role)}">Open your dashboard</a>`;
  }
  if (login) login.addEventListener('submit', async event => {
    event.preventDefault();
    try {
      session = await api('POST', '/api/auth/login', formValues(login));
      localStorage.setItem('bb', JSON.stringify(session));
      window.location.href = routeForRole(session.role);
    } catch (error) {
      showMessage('#loginMsg', error.message);
    }
  });
  if (register) register.addEventListener('submit', async event => {
    event.preventDefault();
    try {
      session = await api('POST', '/api/auth/register', formValues(register));
      localStorage.setItem('bb', JSON.stringify(session));
      window.location.href = routeForRole(session.role);
    } catch (error) {
      showMessage('#regMsg', error.message);
    }
  });
}

async function loadAppointments() {
  const list = $('#apptList');
  if (!list) return;
  try {
    const rows = await api('GET', '/api/appointments/mine');
    list.innerHTML = renderTable(rows, [
      { label: 'Centre', key: 'centerName' },
      { label: 'When', key: 'appointmentDate', render: dateTime },
      { label: 'Status', key: 'status' }
    ]);
  } catch (error) {
    list.innerHTML = `<p class="notice">${escapeHtml(error.message)}</p>`;
  }
}

function initializeDonor() {
  if (!requireRole('donor')) return;
  loadAppointments();
  const appointment = $('#appointmentForm');
  if (!appointment) return;
  appointment.addEventListener('submit', async event => {
    event.preventDefault();
    try {
      await api('POST', '/api/appointments', formValues(appointment));
      showMessage('#apptMsg', 'Appointment booked.', true);
      appointment.reset();
      loadAppointments();
    } catch (error) {
      showMessage('#apptMsg', error.message);
    }
  });
}

async function loadRequests() {
  const list = $('#requestList');
  if (!list) return;
  try {
    const rows = await api('GET', '/api/requests');
    list.innerHTML = renderTable(rows, [
      { label: 'Patient', key: 'patientName' },
      { label: 'Blood group', key: 'bloodGroup' },
      { label: 'Units', key: 'unitsNeeded' },
      { label: 'Urgency', key: 'urgency' },
      { label: 'Status', key: 'status' }
    ]);
  } catch (error) {
    list.innerHTML = `<p class="notice">${escapeHtml(error.message)}</p>`;
  }
}

function initializeHospital() {
  if (!requireRole('hospital') && session?.role !== 'doctor') return;
  loadRequests();
  const hospitalName = $('#hospitalName');
  if (hospitalName && session.hospitalName) hospitalName.value = session.hospitalName;
  const request = $('#requestForm');
  if (!request) return;
  request.addEventListener('submit', async event => {
    event.preventDefault();
    try {
      await api('POST', '/api/requests', formValues(request));
      showMessage('#requestMsg', 'Blood request submitted.', true);
      request.reset();
      loadRequests();
    } catch (error) {
      showMessage('#requestMsg', error.message);
    }
  });
}

function statusTag(status) {
  const s = String(status || '');
  const cls = ['Available', 'Completed', 'Approved', 'Fulfilled', 'Sent', 'Simulated'].includes(s) ? 'ok'
    : ['Critical', 'Emergency', 'Expired', 'Discarded', 'Rejected'].includes(s) ? '' : 'warn';
  return `<span class="tag ${cls}">${escapeHtml(s)}</span>`;
}

function renderKpis(overview) {
  const target = $('#kpis');
  if (!target || !overview) return;
  const total = Number(overview.totalAvailable || 0);
  const low = (overview.lowStock || []).length;
  const cards = [
    ['Available units', total, total ? 'good' : 'alert'],
    ['Low / out groups', low, low ? 'alert' : 'good'],
    ['In quarantine', Number(overview.quarantine || 0), ''],
    ['Expiring soon', Number(overview.expiringSoon || 0), Number(overview.expiringSoon || 0) ? 'warn' : ''],
    ['Pending requests', Number(overview.pendingRequests || 0), ''],
    ['Critical requests', Number(overview.criticalRequests || 0), Number(overview.criticalRequests || 0) ? 'alert' : 'good'],
    ['SMS sent', Number(overview.smsSent || 0), ''],
    ['SMS mode', escapeHtml(overview.smsMode || 'SIMULATED'), '']
  ];
  target.innerHTML = cards.map(([label, value, cls]) => `<div class="kpi ${cls}"><b>${value}</b><span>${label}</span></div>`).join('');
}

function renderSmsPanel(overview) {
  const target = $('#smsPanel');
  if (!target || !overview) return;
  const list = (overview.campaigns || []).slice(0, 8);
  target.innerHTML = list.length ? list.map(c =>
    `<div class="stock"><span>${escapeHtml(c.bloodGroup || '?')} · ${escapeHtml(c.urgency || 'Normal')} · ${escapeHtml(c.mode || 'SIMULATED')}</span>` +
    `<b>${Number(c.sent || 0)}/${Number(c.matched || 0)} sent · ${Number(c.responded || 0)} booked ${statusTag(c.status)}</b></div>`
  ).join('') : '<p class="sub">No SMS mobilization campaigns yet. Submit a Critical request to trigger donor alerts automatically.</p>';
}

function renderMobilizeBox(requests) {
  const target = $('#mobilizeBox');
  if (!target) return;
  const pending = (requests || []).filter(r => !['Approved', 'Fulfilled', 'Rejected', 'Cancelled'].includes(r.status)).slice(0, 6);
  if (!pending.length) { target.innerHTML = ''; return; }
  target.innerHTML = '<strong>Mobilize donors by SMS</strong>' + pending.map(r =>
    `<div class="stock"><span>#${Number(r.requestId)} ${escapeHtml(r.bloodGroup || '')} × ${Number(r.unitsNeeded || 1)} · ${escapeHtml(r.hospitalName || '')}</span>` +
    `<button class="small" data-action="mobilize" data-id="${Number(r.requestId)}">Send SMS alerts</button></div>`
  ).join('');
}

function renderDriveStats(drives) {
  const target = $('#driveStats');
  if (!target) return;
  target.innerHTML = (drives && drives.length) ? drives.slice(0, 5).map(d =>
    `<div class="stock"><span>${escapeHtml(d.title)} · ${escapeHtml(d.driveDate || '')}</span>` +
    `<b>${Number(d.checkedIn || 0)} checked in / ${Number(d.registered || 0)} booked · ${Number(d.completed || 0)} donations · ${Number(d.unitsCollected || 0)} bags</b></div>`
  ).join('') : '<p class="sub">No drive activity yet.</p>';
}

function renderAudit(entries) {
  const target = $('#auditLog');
  if (!target) return;
  target.innerHTML = (entries && entries.length) ? entries.slice(0, 30).map(e =>
    `<div class="stock"><span>${dateTime(e.at)} · ${escapeHtml(e.actorEmail || e.actorRole || 'system')}</span><b>${escapeHtml(e.action)} ${e.fromStatus ? escapeHtml(e.fromStatus) + ' → ' + escapeHtml(e.toStatus) : ''}</b></div>` +
    (e.details ? `<div style="font-size:11px;color:var(--mute);padding-bottom:6px">${escapeHtml(e.details)}</div>` : '')
  ).join('') : '<p class="sub">No audit records yet.</p>';
}

function renderQrPass(code, label) {
  const target = $('#qrPass');
  if (!target || !code) return;
  const svg = window.BBRealtime ? window.BBRealtime.qrSvg(code) : '';
  target.innerHTML = (svg || '<p class="sub">QR library unavailable.</p>') +
    `<div><strong>${escapeHtml(label || 'Donor pass')}</strong><br><code>${escapeHtml(code)}</code><br><small>Print or scan at the check-in desk.</small></div>`;
}

async function loadAdmin() {
  if (!requireRole('admin')) return;
  try {
    const [requests, appointments, inventory, overview, audit, sms] = await Promise.all([
      api('GET', '/api/admin/requests'),
      api('GET', '/api/appointments/all'),
      api('GET', '/api/admin/inventory'),
      api('GET', '/api/staff/overview'),
      api('GET', '/api/staff/audit'),
      api('GET', '/api/staff/sms')
    ]);
    liveOverview = overview;
    renderKpis(overview);
    renderSmsPanel(overview);
    renderMobilizeBox(requests);
    renderDriveStats(overview.drives);
    renderAudit(audit);

    $('#adminRequests').innerHTML = renderTable(requests, [
      { label: 'ID', key: 'requestId' },
      { label: 'Patient', key: 'patientName' },
      { label: 'Hospital', key: 'hospitalName' },
      { label: 'Group', key: 'bloodGroup' },
      { label: 'Component', key: 'componentType' },
      { label: 'Units', key: 'unitsNeeded' },
      { label: 'Urgency', key: 'urgency', render: statusTag },
      { label: 'Status', key: 'status', render: statusTag },
      { label: 'Donors', key: 'notifiedDonors', render: (v, row) => `${Number(v || 0)} notified / ${Number(row.respondedDonors || 0)} booked` }
    ], row => ['Approved', 'Fulfilled', 'Rejected']
      .filter(status => status !== row.status)
      .map(status => `<button class="small" data-action="request-status" data-id="${Number(row.requestId)}" data-status="${status}">${status}</button>`).join(''));

    $('#adminAppointments').innerHTML = renderTable(appointments, [
      { label: 'ID', key: 'appointmentId' },
      { label: 'Donor ID', key: 'donorId' },
      { label: 'Centre', key: 'centerName' },
      { label: 'When', key: 'appointmentDate', render: dateTime },
      { label: 'Pass', key: 'qrToken', render: (v, row) => v ? `<button class="small" data-action="show-qr" data-code="${escapeHtml(v)}">${escapeHtml(v)}</button>` : '' },
      { label: 'Status', key: 'status', render: statusTag }
    ], row => row.status === 'Scheduled'
      ? `<button class="small" data-action="complete-appointment" data-id="${Number(row.appointmentId)}">Mark completed</button>` : '');

    const quarantined = inventory.filter(b => b.status === 'Quarantine');
    $('#quarantineList').innerHTML = quarantined.length ? quarantined.map(b =>
      `<div class="stock"><span>Bag #${Number(b.bagId)} · ${escapeHtml(b.bloodGroup || '')} ${escapeHtml(b.componentType || '')}</span>` +
      `<span class="btn-row"><button class="small" data-action="screen-bag" data-id="${Number(b.bagId)}" data-result="negative">Screen &amp; release</button>` +
      `<button class="small" data-action="screen-bag" data-id="${Number(b.bagId)}" data-result="reactive">Discard (reactive)</button></span></div>`
    ).join('') : '<p class="sub">No bags awaiting screening.</p>';

    $('#adminInventory').innerHTML = renderTable(inventory, [
      { label: 'Bag', key: 'bagId' },
      { label: 'Group', key: 'bloodGroup' },
      { label: 'Component', key: 'componentType' },
      { label: 'Expires', key: 'expirationDate' },
      { label: 'Status', key: 'status', render: statusTag }
    ], row => {
      if (row.status === 'Quarantine') return `<button class="small" data-action="screen-bag" data-id="${Number(row.bagId)}" data-result="negative">Screen &amp; release</button>`;
      if (['Expired', 'Discarded', 'Issued', 'Dispatched'].includes(row.status)) return '';
      return ['Reserved', 'Dispatched', 'Discarded']
        .filter(status => status !== row.status)
        .map(status => `<button class="small" data-action="bag-status" data-id="${Number(row.bagId)}" data-status="${status}">${status}</button>`).join('');
    });
  } catch (error) {
    const target = $('#adminError');
    if (target) target.textContent = error.message;
  }
}

function initializeAdminForms() {
  const bag = $('#bagForm');
  if (bag) bag.addEventListener('submit', async event => {
    event.preventDefault();
    const values = formValues(bag);
    const screened = bag.querySelector('[name=screened]')?.checked;
    try {
      const saved = await api('POST', `/api/admin/inventory${screened ? '?screened=true' : ''}`, values);
      showMessage('#bagMsg', `Bag #${saved.bagId} collected into ${saved.status}.`, true);
      bag.reset();
      renderQrPass('BAG:' + saved.bagId, `${saved.bloodGroup} ${saved.componentType} · ${saved.status}`);
      loadAdmin();
    } catch (error) { showMessage('#bagMsg', error.message); }
  });
  const drive = $('#driveForm');
  if (drive) drive.addEventListener('submit', async event => {
    event.preventDefault();
    try {
      await api('POST', '/api/admin/drives', formValues(drive));
      showMessage('#driveMsg', 'Blood drive published — live board updated.', true);
      drive.reset();
      loadDrives('#adminUpcomingDrives');
      loadAdmin();
    } catch (error) { showMessage('#driveMsg', error.message); }
  });
  const facility = $('#facilityForm');
  if (facility) facility.addEventListener('submit', async event => {
    event.preventDefault();
    try {
      await api('POST', '/api/staff/facilities', formValues(facility));
      showMessage('#facilityMsg', 'Partner facility added to the network.', true);
      facility.reset();
      const cfg = await window.BBRealtime.start();
      if (cfg) window.BBRealtime.renderFacilities(cfg.facilities);
      loadAdmin();
    } catch (error) { showMessage('#facilityMsg', error.message); }
  });
  const alertForm = $('#alertForm');
  if (alertForm) alertForm.addEventListener('submit', async event => {
    event.preventDefault();
    const f = formValues(alertForm);
    try {
      const res = await api('POST', '/api/staff/alerts', {
        level: f.level, title: f.title, message: f.message,
        sound: alertForm.querySelector('[name=sound]').checked,
        public: alertForm.querySelector('[name=public]').checked,
        facilityId: window.BBRealtime?.getFacility() || null
      });
      showMessage('#alertMsg', `Alert broadcast to ${res.sent}.`, true);
    } catch (error) { showMessage('#alertMsg', error.message); }
  });
  const checkin = $('#checkinForm');
  if (checkin) checkin.addEventListener('submit', async event => {
    event.preventDefault();
    try {
      const result = await api('POST', '/api/staff/checkin', formValues(checkin));
      showMessage('#checkinMsg', result.message, true);
      renderQrPass(result.qrToken || checkin.elements.code.value, result.donorName || 'Donor pass');
      loadAdmin();
    } catch (error) { showMessage('#checkinMsg', error.message); }
  });
  const scanBtn = $('#scanQr');
  if (scanBtn) scanBtn.addEventListener('click', toggleCamera);
  const bannerClose = $('#bb-alert-close');
  if (bannerClose) bannerClose.addEventListener('click', () => $('#bb-alert-banner').classList.remove('show'));
}

async function toggleCamera() {
  const video = $('#qrVideo');
  if (!video) return;
  if (qrStream) {
    qrStream.getTracks().forEach(t => t.stop()); qrStream = null;
    video.style.display = 'none'; return;
  }
  if (!navigator.mediaDevices?.getUserMedia || !window.BarcodeDetector) {
    toast('Camera QR scanning needs a secure browser with BarcodeDetector. You can type the pass code instead.');
    return;
  }
  try {
    qrStream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } });
    video.srcObject = qrStream;
    video.style.display = 'block';
    await video.play();
    const detector = new window.BarcodeDetector({ formats: ['qr_code'] });
    const tick = async () => {
      if (!qrStream) return;
      try {
        const codes = await detector.detect(video);
        if (codes.length) {
          const raw = codes[0].rawValue || '';
          const code = raw.includes('BB') ? raw.match(/BB[A-Z2-9]{7}/)?.[0] || raw : raw;
          const input = $('#checkinForm [name=code]');
          if (input) input.value = code;
          qrStream.getTracks().forEach(t => t.stop()); qrStream = null;
          video.style.display = 'none';
          $('#checkinForm').requestSubmit();
          return;
        }
      } catch (_) {}
      requestAnimationFrame(tick);
    };
    requestAnimationFrame(tick);
  } catch (e) { toast('Camera unavailable: ' + e.message); }
}

document.addEventListener('click', async event => {
  const button = event.target.closest('button[data-action]');
  if (!button) return;
  const id = Number(button.dataset.id);
  try {
    if (button.dataset.action === 'request-status') {
      await api('PUT', `/api/admin/requests/${id}?status=${encodeURIComponent(button.dataset.status)}`);
      toast('Request status updated.');
      await loadAdmin();
    } else if (button.dataset.action === 'bag-status') {
      await api('PUT', `/api/admin/inventory/${id}?status=${encodeURIComponent(button.dataset.status)}`);
      toast('Inventory status updated.');
      await loadAdmin();
    } else if (button.dataset.action === 'complete-appointment') {
      await api('PUT', `/api/appointments/${id}/complete`);
      toast('Appointment marked completed.');
      await loadAdmin();
    } else if (button.dataset.action === 'mobilize') {
      const res = await api('POST', `/api/requests/${id}/mobilize`);
      toast(`SMS campaign started: ${res.matched} donor(s) via ${res.mode}.`);
      await loadAdmin();
    } else if (button.dataset.action === 'screen-bag') {
      await api('POST', `/api/staff/inventory/${id}/screen`, { result: button.dataset.result });
      toast(button.dataset.result === 'negative' ? 'Bag screened and released.' : 'Reactive bag discarded.');
      await loadAdmin();
    } else if (button.dataset.action === 'show-qr') {
      renderQrPass(button.dataset.code, 'Donor appointment pass');
    }
  } catch (error) {
    toast(error.message);
  }
});

function setLive(connected) {
  document.querySelectorAll('[data-live]').forEach(element => {
    element.classList.toggle('on', connected);
    const text = element.querySelector('[data-live-text]');
    if (text) text.textContent = connected ? 'Live updates connected' : 'Reconnecting to live updates';
  });
}

function showAlertBanner(title, message, level) {
  const banner = $('#bb-alert-banner');
  if (!banner) return;
  const key = title + '|' + message;
  if (key === lastAlertKey) return;
  lastAlertKey = key;
  $('#bb-alert-text').textContent = `${title || 'Live alert'} — ${message || ''}`;
  banner.style.background = level === 'critical' ? '#991b1b' : level === 'success' ? '#166534' : '#92400e';
  banner.classList.add('show');
}

function refreshCurrentPage(reason) {
  if (page === 'home') { loadHomeSummary(); loadDrives('#featuredDrives'); }
  if (page === 'inventory') { loadInventory(); if (selectedGroup) searchInventory(selectedGroup); }
  if (page === 'drives') { loadDrives('#driveList'); }
  if (page === 'user') initializeUserDashboard();
  if (page === 'donor') loadAppointments();
  if (page === 'hospital') loadRequests();
  if (page === 'admin' && session?.role === 'admin') loadAdmin();
}

function connectLiveUpdates() {
  const rt = window.BBRealtime;
  if (!rt) {
    socketRetry = setTimeout(connectLiveUpdates, 2000);
    return;
  }
  rt.on('status', info => setLive(info.connected));
  rt.on('config', () => { if (page === 'admin') loadAdmin(); });
  rt.on('facilityChange', () => { lastAlertKey = ''; refreshCurrentPage('facility'); });
  rt.on('inventory', message => {
    if (message.facilityId && rt.getFacility() && String(message.facilityId) !== String(rt.getFacility())) return;
    refreshCurrentPage('inventory');
  });
  rt.on('stockHealth', message => {
    if (page === 'admin') renderKpis({ ...(liveOverview || {}), quarantine: message.quarantine, expiringSoon: message.expiringSoon, lowStock: message.lowStock });
  });
  rt.on('request', message => {
    if (session?.role === 'admin' || session?.role === 'doctor') {
      toast(`${message.urgency || 'Normal'} request: ${message.units} unit(s) of ${message.bloodGroup}`);
      showAlertBanner('New blood request', `${message.units} unit(s) of ${message.bloodGroup} · ${message.urgency} · ${message.hospitalName || ''}`, message.urgency);
    }
    refreshCurrentPage('request');
  });
  rt.on('publicRequest', message => {
    if (!session) toast(`${message.urgency || ''} need: ${message.units} unit(s) of ${message.bloodGroup} at ${message.hospitalName || 'a hospital'}`);
  });
  rt.on('requestUpdate', () => refreshCurrentPage('requestUpdate'));
  rt.on('myRequest', () => loadRequests());
  rt.on('myAppointment', () => loadAppointments());
  rt.on('appointment', message => {
    if (session?.role === 'admin') toast(`Donor check-in: ${message.action} · ${message.donorName || ''} (${message.status})`);
    refreshCurrentPage('appointment');
  });
  rt.on('driveStats', message => renderDriveStats([message.stats]));
  rt.on('mobilization', message => {
    if (session?.role === 'admin') toast(`SMS campaign: ${message.sent}/${message.matched} sent · ${message.responded} booked`);
    if (page === 'admin') loadAdmin();
  });
  rt.on('audit', () => { if (page === 'admin') loadAdmin(); });
  rt.on('alert', message => showAlertBanner(message.title, message.message, message.level));
  rt.on('publicAlert', message => showAlertBanner(message.title, message.message, message.level));
  rt.on('poll', () => refreshCurrentPage('poll'));
  rt.start();
}

initializeHeader();
populateSelects();
initializeAccount();
if (page === 'home') {
  loadHomeSummary();
  loadDrives('#featuredDrives');
}
if (page === 'user') initializeUserDashboard();
if (page === 'inventory') loadInventory();
if (page === 'drives') loadDrives('#driveList');
if (page === 'donor') initializeDonor();
if (page === 'hospital') initializeHospital();
if (page === 'admin') {
  if (requireRole('admin')) {
    loadAdmin();
    initializeAdminForms();
  }
}
connectLiveUpdates();
