(() => {
  const TOKEN_KEY = 'blossomheart_token';

  const state = {
    token: localStorage.getItem(TOKEN_KEY) || '',
    user: null,
    stats: {},
    tasks: [],
    vault: [],
    undoHistory: [],
    currentView: 'overview',
    heartsEnabled: true,
    regAvatar: 'heart-bunny',
    profAvatar: 'heart-bunny',
    uploadedImageData: null,
    timer: {
      totalSeconds: 25 * 60,
      remainingSeconds: 25 * 60,
      intervalId: null,
      running: false
    },
    draw: {
      tool: 'pen',
      color: '#e84a7f',
      size: 6,
      drawing: false,
      strokes: []
    }
  };

  const VIEW_META = {
    overview: ['Sweet Overview', 'Your daily heart progress & highlights synced with MySQL'],
    tasks: ['My Heart Tasks', 'Manage tasks, priorities, due dates, and attachments'],
    priority: ['Priority Heart Board', 'Organize urgent love, sweet focus, and gentle pace tasks'],
    creative: ['Creative Studio & Vault', 'Save texts, upload images, and paint heart drawings to MySQL'],
    focus: ['Heart Focus Timer', 'Mindful Pomodoro sessions linked to your tasks'],
    undo: ['Undo History', 'Time-travel your changes with real MySQL JDBC rollbacks'],
    profile: ['Profile & Pink Theme', 'Customize your identification avatar, goal, and palette']
  };

  const AVATAR_FILES = {
    'heart-bunny': 'assets/avatar-heart-bunny.svg',
    'blossom-cat': 'assets/avatar-blossom-cat.svg',
    'sparkle-star': 'assets/avatar-sparkle-star.svg',
    'sweet-rose': 'assets/avatar-sweet-rose.svg'
  };

  const CATEGORY_META = {
    Personal: { img: 'assets/cat-personal.svg', tagline: 'Daily heart notes' },
    Study: { img: 'assets/cat-study.svg', tagline: 'Learning & books' },
    Work: { img: 'assets/cat-work.svg', tagline: 'Career & projects' },
    'Self-Care': { img: 'assets/cat-selfcare.svg', tagline: 'Mind & wellness' },
    Shopping: { img: 'assets/cat-shopping.svg', tagline: 'Lists & treats' },
    Creative: { img: 'assets/cat-creative.svg', tagline: 'Art & inspiration' }
  };

  function catImage(category) {
    return (CATEGORY_META[category] && CATEGORY_META[category].img) || 'assets/logo-heart.svg';
  }

  function renderCategoryPill(category) {
    const safeCat = escapeHtml(category || 'Personal');
    return `<span class="pill cat-pill"><img src="${catImage(category)}" alt="" class="cat-pill-img" />${safeCat}</span>`;
  }

  const $ = (sel) => document.querySelector(sel);
  const $$ = (sel) => Array.from(document.querySelectorAll(sel));

  function escapeHtml(str) {
    return String(str ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function toast(msg) {
    const box = $('#toast-container');
    const el = document.createElement('div');
    el.className = 'toast';
    el.textContent = msg;
    box.appendChild(el);
    setTimeout(() => el.remove(), 3200);
  }

  function burstHearts(x, y) {
    const layer = $('#heart-burst-layer');
    const icons = ['💗', '💖', '🌸', '💕', '✨'];
    for (let i = 0; i < 10; i++) {
      const p = document.createElement('span');
      p.className = 'burst-particle';
      p.textContent = icons[i % icons.length];
      p.style.left = `${x}px`;
      p.style.top = `${y}px`;
      const angle = (Math.PI * 2 * i) / 10;
      const dist = 42 + Math.random() * 48;
      p.style.setProperty('--dx', `${Math.cos(angle) * dist}px`);
      p.style.setProperty('--dy', `${Math.sin(angle) * dist - 18}px`);
      layer.appendChild(p);
      setTimeout(() => p.remove(), 950);
    }
  }

  async function api(path, options = {}) {
    const headers = { 'Content-Type': 'application/json', ...(options.headers || {}) };
    if (state.token) {
      headers['Authorization'] = `Bearer ${state.token}`;
    }
    const res = await fetch(path, { ...options, headers });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      throw new Error(data.error || `Request failed (${res.status})`);
    }
    return data;
  }

  // FLOATING HEARTS AMBIENCE
  function initFloatingHearts() {
    const container = $('#floating-hearts');
    container.innerHTML = '';
    const symbols = ['♥', '♡', '💗', '✿', '💕'];
    for (let i = 0; i < 18; i++) {
      const h = document.createElement('span');
      h.className = 'floating-heart';
      h.textContent = symbols[i % symbols.length];
      h.style.left = `${Math.random() * 100}%`;
      h.style.fontSize = `${14 + Math.random() * 18}px`;
      h.style.animationDuration = `${10 + Math.random() * 12}s`;
      h.style.animationDelay = `${-Math.random() * 16}s`;
      container.appendChild(h);
    }
  }

  // AUTHENTICATION FLOW
  async function checkHealth() {
    const pill = $('#auth-db-pill');
    try {
      const res = await api('/api/health');
      pill.innerHTML = res.dbValid
        ? '<span class="dot"></span> MySQL JDBC Connected'
        : '<span class="dot" style="background:#f59e0b"></span> MySQL Check Warning';
    } catch (e) {
      pill.innerHTML = '<span class="dot" style="background:#ef4444"></span> Backend Offline';
    }
  }

  function showAuth() {
    $('#auth-screen').classList.remove('hidden');
    $('#app-shell').classList.add('hidden');
  }

  function showApp() {
    $('#auth-screen').classList.add('hidden');
    $('#app-shell').classList.remove('hidden');
  }

  function saveAuthSession(authData) {
    state.token = authData.token;
    state.user = authData.user;
    localStorage.setItem(TOKEN_KEY, state.token);
  }

  async function bootSession() {
    if (!state.token) {
      showAuth();
      return;
    }
    try {
      const me = await api('/api/auth/me');
      state.user = me.user;
      showApp();
      await refreshAll();
    } catch {
      state.token = '';
      localStorage.removeItem(TOKEN_KEY);
      showAuth();
    }
  }

  async function refreshAll() {
    const [dash, tasksRes, vaultRes, undoRes] = await Promise.all([
      api('/api/dashboard'),
      api('/api/tasks'),
      api('/api/vault'),
      api('/api/undo')
    ]);
    state.user = dash.user;
    state.stats = dash.stats || {};
    state.tasks = tasksRes.tasks || [];
    state.vault = vaultRes.items || [];
    state.undoHistory = undoRes.history || [];

    applyUserToUi();
    populateTaskSelects();
    renderOverview();
    renderTasks();
    renderPriorityBoard();
    renderVaultGallery();
    renderUndoHistory();
  }

  function applyUserToUi() {
    const u = state.user;
    if (!u) return;
    document.body.setAttribute('data-theme', u.themeAccent || 'rose-blush');
    const avatarSrc = AVATAR_FILES[u.avatarId] || AVATAR_FILES['heart-bunny'];
    $('#sidebar-avatar').src = avatarSrc;
    $('#sidebar-display-name').textContent = u.displayName || u.username;
    $('#sidebar-username').textContent = `@${u.username}`;

    $('#overview-greeting').textContent = `Hello, ${u.displayName || u.username}!`;
    $('#overview-affirmation').textContent = `"${u.affirmation || 'Every tiny step blooms into something lovely.'}"`;

    // Profile form values
    $('#prof-display-name').value = u.displayName || '';
    $('#prof-daily-goal').value = u.dailyGoal || 5;
    $('#prof-affirmation').value = u.affirmation || '';
    $('#prof-theme').value = u.themeAccent || 'rose-blush';
    state.profAvatar = u.avatarId || 'heart-bunny';
    $$('#prof-avatar-picker .avatar-option').forEach((btn) => {
      btn.classList.toggle('selected', btn.dataset.avatar === state.profAvatar);
    });

    // Badges
    const openTasks = state.tasks.filter((t) => t.status !== 'COMPLETED').length;
    const highOpen = state.tasks.filter((t) => t.status !== 'COMPLETED' && t.priority === 'HIGH').length;
    const activeUndo = state.undoHistory.filter((h) => !h.isUndone).length;
    $('#badge-tasks').textContent = openTasks;
    $('#badge-high').textContent = highOpen;
    $('#badge-vault').textContent = state.vault.length;
    $('#badge-undo').textContent = activeUndo;
  }

  function populateTaskSelects() {
    const selects = $$('.task-link-select');
    selects.forEach((sel) => {
      const current = sel.value;
      const isFilter = sel.id === 'vault-filter-task';
      sel.innerHTML = isFilter
        ? '<option value="">All Tasks &amp; Standalone</option>'
        : '<option value="">Standalone (No Task Link)</option>';
      state.tasks.forEach((t) => {
        const opt = document.createElement('option');
        opt.value = t.id;
        opt.textContent = `${t.title}`;
        sel.appendChild(opt);
      });
      if (current) sel.value = current;
    });
  }

  // NAVIGATION
  function switchView(view) {
    state.currentView = view;
    $$('.nav-item').forEach((b) => b.classList.toggle('active', b.dataset.view === view));
    $$('.view-section').forEach((sec) => sec.classList.toggle('active', sec.id === `view-${view}`));
    const [title, sub] = VIEW_META[view] || ['Dashboard', ''];
    $('#view-title').textContent = title;
    $('#view-subtitle').textContent = sub;
    $('#sidebar').classList.remove('open');
  }

  // RENDER OVERVIEW
  function renderOverview() {
    const s = state.stats;
    const u = state.user || {};
    const goal = Math.max(1, u.dailyGoal || 5);
    const doneToday = s.completedToday || 0;
    const pct = Math.min(100, Math.round((doneToday / goal) * 100));
    $('#goal-meter-fill').style.height = `${pct}%`;
    $('#goal-meter-text').textContent = `${doneToday} / ${goal}`;

    const vaultTotal = (s.vaultTexts || 0) + (s.vaultImages || 0) + (s.vaultDrawings || 0);
    $('#stat-total').textContent = s.totalTasks || 0;
    $('#stat-completed').textContent = s.completedTasks || 0;
    $('#stat-high').textContent = s.highOpen || 0;
    $('#stat-vault').textContent = vaultTotal;
    $('#stat-focus').textContent = `${s.focusMinutes || 0}m`;
    $('#stat-undo').textContent = s.activeUndos || 0;

    // Category Showcase Cards with Images
    const catGrid = $('#overview-categories');
    if (catGrid) {
      catGrid.innerHTML = Object.entries(CATEGORY_META).map(([cat, meta]) => {
        const count = state.tasks.filter((t) => t.category === cat && t.status !== 'COMPLETED').length;
        return `
          <button type="button" class="category-card" data-cat-jump="${escapeHtml(cat)}">
            <img src="${meta.img}" alt="${escapeHtml(cat)}" class="category-card-img" />
            <div class="category-card-meta">
              <div class="category-card-name">${escapeHtml(cat)}</div>
              <div class="category-card-sub">${count} open • ${escapeHtml(meta.tagline)}</div>
            </div>
          </button>
        `;
      }).join('');
    }

    // Spotlight: Top 4 open tasks
    const spot = $('#overview-spotlight');
    const open = state.tasks.filter((t) => t.status !== 'COMPLETED').slice(0, 4);
    if (!open.length) {
      spot.innerHTML = '<div class="empty-state">🌸 All tasks completed! Add a new sweet goal above.</div>';
    } else {
      spot.innerHTML = open.map((t) => `
        <div class="task-card">
          <div class="task-left">
            <button class="heart-check" data-action="toggle" data-id="${t.id}" title="Complete Task">♥</button>
            <div>
              <div class="task-title">${t.isPinned ? '📌 ' : ''}${escapeHtml(t.title)}</div>
              <div class="task-badges">
                <span class="pill prio-${t.priority}">${prioLabel(t.priority)}</span>
                ${renderCategoryPill(t.category)}
                ${t.dueDate ? `<span class="pill date-pill">📅 ${escapeHtml(t.dueDate)}</span>` : ''}
              </div>
            </div>
          </div>
        </div>
      `).join('');
    }

    // Vault preview
    const vPrev = $('#overview-vault-preview');
    const recents = state.vault.slice(0, 4);
    if (!recents.length) {
      vPrev.innerHTML = '<div class="empty-state">🎨 Save a note, photo, or drawing in Creative Vault!</div>';
    } else {
      vPrev.innerHTML = recents.map((item) => `
        <div class="vault-card">
          <div class="vault-card-title">${typeIcon(item.itemType)} ${escapeHtml(item.title)}</div>
          ${item.mediaData
            ? `<img src="${item.mediaData}" class="vault-media" data-lightbox="${item.id}" alt="${escapeHtml(item.title)}" />`
            : `<div class="vault-note-body" style="background:${escapeHtml(item.colorTag)}">${escapeHtml(item.textContent || '')}</div>`}
        </div>
      `).join('');
    }
  }

  function prioLabel(p) {
    if (p === 'HIGH') return '❤️ High';
    if (p === 'LOW') return '🩷 Low';
    return '💗 Medium';
  }

  function typeIcon(type) {
    if (type === 'IMAGE') return '🖼️';
    if (type === 'DRAWING') return '🎨';
    return '📝';
  }

  // RENDER TASKS
  function renderCategoryStrip() {
    const strip = $('#tasks-category-strip');
    if (!strip) return;
    const current = $('#filter-category').value;
    const chips = [
      `<button type="button" class="cat-chip ${current === 'ALL' ? 'active' : ''}" data-cat-filter="ALL">
        <img src="assets/logo-heart.svg" alt="" class="cat-chip-img" />
        <span>All (${state.tasks.length})</span>
      </button>`
    ];
    Object.entries(CATEGORY_META).forEach(([cat, meta]) => {
      const count = state.tasks.filter((t) => t.category === cat).length;
      chips.push(`
        <button type="button" class="cat-chip ${current === cat ? 'active' : ''}" data-cat-filter="${escapeHtml(cat)}">
          <img src="${meta.img}" alt="${escapeHtml(cat)}" class="cat-chip-img" />
          <span>${escapeHtml(cat)} (${count})</span>
        </button>
      `);
    });
    strip.innerHTML = chips.join('');
  }

  function renderTasks() {
    renderCategoryStrip();
    const query = ($('#task-search').value || '').toLowerCase().trim();
    const fPrio = $('#filter-priority').value;
    const fStat = $('#filter-status').value;
    const fCat = $('#filter-category').value;

    const filtered = state.tasks.filter((t) => {
      if (fPrio !== 'ALL' && t.priority !== fPrio) return false;
      if (fStat !== 'ALL' && t.status !== fStat) return false;
      if (fCat !== 'ALL' && t.category !== fCat) return false;
      if (query) {
        const hay = `${t.title} ${t.description} ${t.category}`.toLowerCase();
        if (!hay.includes(query)) return false;
      }
      return true;
    });

    const list = $('#tasks-list');
    if (!filtered.length) {
      list.innerHTML = '<div class="empty-state">💗 No matching tasks yet. Add one above or adjust filters!</div>';
      return;
    }

    list.innerHTML = filtered.map((t) => {
      const done = t.status === 'COMPLETED';
      return `
        <div class="task-card ${done ? 'completed' : ''}">
          <div class="task-left">
            <button class="heart-check ${done ? 'checked' : ''}" data-action="toggle" data-id="${t.id}" title="Toggle Complete">
              ${done ? '♥' : '♡'}
            </button>
            <div>
              <div class="task-title">${t.isPinned ? '📌 ' : ''}${escapeHtml(t.title)}</div>
              ${t.description ? `<div class="task-desc">${escapeHtml(t.description)}</div>` : ''}
              <div class="task-badges">
                <span class="pill prio-${t.priority}">${prioLabel(t.priority)}</span>
                <span class="pill status-pill">${escapeHtml(t.status.replace('_', ' '))}</span>
                ${renderCategoryPill(t.category)}
                ${t.dueDate ? `<span class="pill date-pill">📅 ${escapeHtml(t.dueDate)}</span>` : ''}
                ${t.attachmentCount > 0 ? `<button class="pill attach-pill" data-action="open-attachments" data-id="${t.id}">📎 ${t.attachmentCount} saved</button>` : ''}
              </div>
            </div>
          </div>
          <div class="task-actions">
            <button class="mini-action-btn ${t.isPinned ? 'pinned' : ''}" data-action="pin" data-id="${t.id}" title="Pin Task">📌</button>
            <button class="mini-action-btn" data-action="attach" data-id="${t.id}" title="Attach Text/Image/Drawing">🎨</button>
            <button class="mini-action-btn" data-action="edit" data-id="${t.id}" title="Edit Task">✏️</button>
            <button class="mini-action-btn" data-action="delete" data-id="${t.id}" title="Delete Task">🗑️</button>
          </div>
        </div>
      `;
    }).join('');
  }

  // RENDER PRIORITY BOARD
  function renderPriorityBoard() {
    const groups = { HIGH: [], MEDIUM: [], LOW: [] };
    state.tasks.forEach((t) => {
      (groups[t.priority] || groups.MEDIUM).push(t);
    });

    ['HIGH', 'MEDIUM', 'LOW'].forEach((prio) => {
      const el = $(`#board-${prio.toLowerCase()}`);
      const list = groups[prio];
      if (!list.length) {
        el.innerHTML = '<div class="empty-state">No tasks in this tier</div>';
        return;
      }
      el.innerHTML = list.map((t) => `
        <div class="board-card ${t.status === 'COMPLETED' ? 'completed' : ''}">
          <div class="task-title">${t.isPinned ? '📌 ' : ''}${escapeHtml(t.title)}</div>
          <div class="task-badges">
            <span class="pill status-pill">${escapeHtml(t.status.replace('_', ' '))}</span>
            ${renderCategoryPill(t.category)}
          </div>
          <div class="board-card-actions">
            <button class="mini-action-btn" data-action="toggle" data-id="${t.id}">${t.status === 'COMPLETED' ? '↩ Reopen' : '♥ Done'}</button>
            ${prio !== 'HIGH' ? `<button class="mini-action-btn" data-action="set-prio" data-prio="HIGH" data-id="${t.id}">↑ High</button>` : ''}
            ${prio !== 'MEDIUM' ? `<button class="mini-action-btn" data-action="set-prio" data-prio="MEDIUM" data-id="${t.id}">• Med</button>` : ''}
            ${prio !== 'LOW' ? `<button class="mini-action-btn" data-action="set-prio" data-prio="LOW" data-id="${t.id}">↓ Low</button>` : ''}
          </div>
        </div>
      `).join('');
    });
  }

  // RENDER CREATIVE VAULT GALLERY
  function renderVaultGallery() {
    const typeFilter = $('#vault-filter-type').value;
    const taskFilter = $('#vault-filter-task').value;
    const q = ($('#vault-search').value || '').toLowerCase().trim();

    const filtered = state.vault.filter((v) => {
      if (typeFilter !== 'ALL' && v.itemType !== typeFilter) return false;
      if (taskFilter && String(v.taskId || '') !== taskFilter) return false;
      if (q) {
        const hay = `${v.title} ${v.textContent || ''} ${v.taskTitle || ''}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });

    const grid = $('#vault-gallery');
    if (!filtered.length) {
      grid.innerHTML = '<div class="empty-state">🌸 No saved texts, images, or drawings match yet. Create one above!</div>';
      return;
    }

    grid.innerHTML = filtered.map((item) => `
      <article class="vault-card">
        <div class="vault-card-head">
          <div>
            <div class="vault-card-title">${typeIcon(item.itemType)} ${escapeHtml(item.title)}</div>
            ${item.taskTitle ? `<span class="pill cat-pill">📎 ${escapeHtml(item.taskTitle)}</span>` : ''}
          </div>
          <div class="task-actions">
            <button class="mini-action-btn" data-vault-fav="${item.id}" title="Favorite">
              ${item.isFavorite ? '💖' : '🤍'}
            </button>
            <button class="mini-action-btn" data-vault-del="${item.id}" title="Delete">🗑️</button>
          </div>
        </div>

        ${item.mediaData
          ? `<img src="${item.mediaData}" class="vault-media" data-lightbox="${item.id}" alt="${escapeHtml(item.title)}" />`
          : ''}
        ${item.textContent
          ? `<div class="vault-note-body" style="background:${escapeHtml(item.colorTag || '#ffe4ec')}">${escapeHtml(item.textContent)}</div>`
          : ''}

        <div class="vault-card-foot">
          <span>${escapeHtml(item.itemType)}</span>
          ${item.itemType === 'TEXT'
            ? `<button class="btn-link" data-copy-text="${item.id}">Copy Text</button>`
            : `<button class="btn-link" data-lightbox="${item.id}">View Full</button>`}
        </div>
      </article>
    `).join('');
  }

  // RENDER UNDO HISTORY
  function renderUndoHistory() {
    const el = $('#undo-list');
    if (!state.undoHistory.length) {
      el.innerHTML = '<div class="empty-state">✨ No actions recorded yet. Create or update tasks to see live MySQL snapshots here!</div>';
      return;
    }
    el.innerHTML = state.undoHistory.map((h) => `
      <div class="undo-item ${h.isUndone ? 'undone' : ''}">
        <div>
          <div class="undo-summary">${escapeHtml(h.summary)}</div>
          <div class="undo-meta">${escapeHtml(h.actionType)} • ${escapeHtml(h.entityType)} • ${escapeHtml(h.createdAt)}</div>
        </div>
        <div>
          ${h.isUndone
            ? '<span class="pill status-pill">✓ Undone</span>'
            : `<button class="btn btn-soft btn-sm" data-undo-id="${h.id}">↩ Undo</button>`}
        </div>
      </div>
    `).join('');
  }

  // TASK ACTIONS & MODAL
  function openTaskModal(task = null) {
    $('#modal-task-id').value = task ? task.id : '';
    $('#task-modal-title').textContent = task ? '✏️ Edit Heart Task' : '♥ New Heart Task';
    $('#modal-task-title').value = task ? task.title : '';
    $('#modal-task-desc').value = task ? (task.description || '') : '';
    $('#modal-task-priority').value = task ? task.priority : 'MEDIUM';
    $('#modal-task-status').value = task ? task.status : 'PENDING';
    $('#modal-task-category').value = task ? task.category : 'Personal';
    $('#modal-task-due').value = task ? (task.dueDate || '') : '';
    $('#modal-task-mood').value = task ? (task.moodHeart || 'sparkle') : 'sparkle';
    $('#modal-task-pin').checked = task ? Boolean(task.isPinned) : false;
    $('#task-modal').classList.remove('hidden');
  }

  async function handleTaskActionClick(e) {
    const btn = e.target.closest('[data-action]');
    if (!btn) return;
    const action = btn.dataset.action;
    const id = Number(btn.dataset.id);
    const task = state.tasks.find((t) => t.id === id);

    try {
      if (action === 'toggle') {
        const res = await api(`/api/tasks/${id}/toggle`, { method: 'POST', body: '{}' });
        if (res.task?.status === 'COMPLETED') {
          const rect = btn.getBoundingClientRect();
          burstHearts(rect.left + 12, rect.top + 12);
          toast('♥ Task completed! Sweet progress!');
        } else {
          toast('Task reopened.');
        }
        await refreshAll();
      } else if (action === 'pin') {
        await api(`/api/tasks/${id}/pin`, { method: 'POST', body: '{}' });
        toast('Updated task pin.');
        await refreshAll();
      } else if (action === 'edit' && task) {
        openTaskModal(task);
      } else if (action === 'delete') {
        await api(`/api/tasks/${id}`, { method: 'DELETE' });
        toast('Task deleted (available in Undo History).');
        await refreshAll();
      } else if (action === 'set-prio' && task) {
        await api(`/api/tasks/${id}`, {
          method: 'PUT',
          body: JSON.stringify({ ...task, priority: btn.dataset.prio })
        });
        toast(`Moved to ${btn.dataset.prio} priority.`);
        await refreshAll();
      } else if (action === 'attach') {
        switchView('creative');
        $('#vault-text-task').value = String(id);
        $('#vault-img-task').value = String(id);
        $('#vault-draw-task').value = String(id);
        toast('Select Text, Image, or Drawing to attach to this task!');
      } else if (action === 'open-attachments') {
        switchView('creative');
        $('#vault-filter-task').value = String(id);
        renderVaultGallery();
      }
    } catch (err) {
      toast(err.message);
    }
  }

  // DRAWING STUDIO
  function initDrawingCanvas() {
    const canvas = $('#draw-canvas');
    const ctx = canvas.getContext('2d');

    function resetWhiteBg() {
      ctx.fillStyle = '#ffffff';
      ctx.fillRect(0, 0, canvas.width, canvas.height);
    }
    resetWhiteBg();
    state.draw.strokes.push(canvas.toDataURL('image/png'));

    function getPos(ev) {
      const rect = canvas.getBoundingClientRect();
      const clientX = ev.touches ? ev.touches[0].clientX : ev.clientX;
      const clientY = ev.touches ? ev.touches[0].clientY : ev.clientY;
      return {
        x: ((clientX - rect.left) / rect.width) * canvas.width,
        y: ((clientY - rect.top) / rect.height) * canvas.height
      };
    }

    function drawHeartStamp(x, y, size, color) {
      const s = size * 2.2;
      ctx.save();
      ctx.translate(x, y);
      ctx.fillStyle = color;
      ctx.beginPath();
      ctx.moveTo(0, s * 0.35);
      ctx.bezierCurveTo(-s * 0.6, -s * 0.25, -s * 0.9, s * 0.45, 0, s * 0.95);
      ctx.bezierCurveTo(s * 0.9, s * 0.45, s * 0.6, -s * 0.25, 0, s * 0.35);
      ctx.fill();
      ctx.restore();
    }

    function startDraw(ev) {
      ev.preventDefault();
      const { x, y } = getPos(ev);
      if (state.draw.tool === 'heart') {
        drawHeartStamp(x, y, state.draw.size + 6, state.draw.color);
        state.draw.strokes.push(canvas.toDataURL('image/png'));
        return;
      }
      state.draw.drawing = true;
      ctx.beginPath();
      ctx.moveTo(x, y);
      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';
      ctx.lineWidth = state.draw.size;
      ctx.strokeStyle = state.draw.tool === 'eraser' ? '#ffffff' : state.draw.color;
    }

    function moveDraw(ev) {
      if (!state.draw.drawing) return;
      ev.preventDefault();
      const { x, y } = getPos(ev);
      ctx.lineTo(x, y);
      ctx.stroke();
    }

    function endDraw() {
      if (!state.draw.drawing) return;
      state.draw.drawing = false;
      ctx.closePath();
      state.draw.strokes.push(canvas.toDataURL('image/png'));
      if (state.draw.strokes.length > 25) state.draw.strokes.shift();
    }

    canvas.addEventListener('mousedown', startDraw);
    canvas.addEventListener('mousemove', moveDraw);
    window.addEventListener('mouseup', endDraw);
    canvas.addEventListener('touchstart', startDraw, { passive: false });
    canvas.addEventListener('touchmove', moveDraw, { passive: false });
    window.addEventListener('touchend', endDraw);

    $$('[data-draw-tool]').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.draw.tool = btn.dataset.drawTool;
        $$('[data-draw-tool]').forEach((b) => b.classList.toggle('active', b === btn));
      });
    });

    $('#draw-size').addEventListener('input', (e) => {
      state.draw.size = Number(e.target.value);
    });

    $$('#draw-swatches .swatch').forEach((sw) => {
      sw.addEventListener('click', () => {
        state.draw.color = sw.dataset.color;
        $('#draw-custom-color').value = sw.dataset.color;
        $$('#draw-swatches .swatch').forEach((b) => b.classList.toggle('active', b === sw));
      });
    });

    $('#draw-custom-color').addEventListener('input', (e) => {
      state.draw.color = e.target.value;
      $$('#draw-swatches .swatch').forEach((b) => b.classList.remove('active'));
    });

    $('#draw-undo-stroke').addEventListener('click', () => {
      if (state.draw.strokes.length <= 1) return;
      state.draw.strokes.pop();
      const prev = state.draw.strokes[state.draw.strokes.length - 1];
      const img = new Image();
      img.onload = () => {
        ctx.clearRect(0, 0, canvas.width, canvas.height);
        ctx.drawImage(img, 0, 0);
      };
      img.src = prev;
    });

    $('#draw-clear').addEventListener('click', () => {
      resetWhiteBg();
      state.draw.strokes.push(canvas.toDataURL('image/png'));
    });

    $('#draw-save-btn').addEventListener('click', async () => {
      const title = $('#vault-draw-title').value.trim() || 'My Pink Sketch';
      const taskIdRaw = $('#vault-draw-task').value;
      const dataUrl = canvas.toDataURL('image/png');
      try {
        await api('/api/vault', {
          method: 'POST',
          body: JSON.stringify({
            itemType: 'DRAWING',
            title,
            textContent: 'Hand-drawn canvas artwork',
            mediaData: dataUrl,
            colorTag: '#ffe4ec',
            taskId: taskIdRaw ? Number(taskIdRaw) : null
          })
        });
        toast('🎨 Drawing saved to MySQL Creative Vault!');
        await refreshAll();
      } catch (err) {
        toast(err.message);
      }
    });
  }

  // IMAGE UPLOADER (CONVERTS/SCALES SAFELY FOR MYSQL STORAGE)
  function handleImageFile(file) {
    if (!file || !file.type.startsWith('image/')) {
      toast('Please select a valid image file.');
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      const img = new Image();
      img.onload = () => {
        const maxDim = 1200;
        let w = img.width;
        let h = img.height;
        if (w > maxDim || h > maxDim) {
          const ratio = Math.min(maxDim / w, maxDim / h);
          w = Math.round(w * ratio);
          h = Math.round(h * ratio);
        }
        const off = document.createElement('canvas');
        off.width = w;
        off.height = h;
        off.getContext('2d').drawImage(img, 0, 0, w, h);
        const compressed = off.toDataURL('image/jpeg', 0.88);
        state.uploadedImageData = compressed;
        $('#vault-img-preview').src = compressed;
        $('#vault-img-preview').classList.remove('hidden');
        $('#img-drop-prompt').classList.add('hidden');
        if (!$('#vault-img-title').value.trim()) {
          $('#vault-img-title').value = file.name.replace(/\.[^.]+$/, '');
        }
      };
      img.src = reader.result;
    };
    reader.readAsDataURL(file);
  }

  // FOCUS TIMER
  function updateTimerDisplay() {
    const rem = state.timer.remainingSeconds;
    const m = String(Math.floor(rem / 60)).padStart(2, '0');
    const s = String(rem % 60).padStart(2, '0');
    $('#timer-display').textContent = `${m}:${s}`;
    const circ = 603.19;
    const frac = state.timer.totalSeconds > 0 ? rem / state.timer.totalSeconds : 1;
    $('#timer-ring-fg').style.strokeDashoffset = String(circ * (1 - frac));
  }

  async function recordFocusSession(mins) {
    const taskIdRaw = $('#focus-task-select').value;
    try {
      await api('/api/focus', {
        method: 'POST',
        body: JSON.stringify({
          taskId: taskIdRaw ? Number(taskIdRaw) : null,
          minutes: mins
        })
      });
      toast(`💗 Logged ${mins}m Heart Focus session to MySQL!`);
      await refreshAll();
    } catch (err) {
      toast(err.message);
    }
  }

  // EVENT BINDINGS
  function bindEvents() {
    // Auth Tabs
    $$('.auth-tab').forEach((tab) => {
      tab.addEventListener('click', () => {
        const which = tab.dataset.authTab;
        $$('.auth-tab').forEach((t) => t.classList.toggle('active', t === tab));
        $('#login-form').classList.toggle('hidden', which !== 'login');
        $('#register-form').classList.toggle('hidden', which !== 'register');
        $('#auth-error').classList.add('hidden');
      });
    });

    $$('#reg-avatar-picker .avatar-option').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.regAvatar = btn.dataset.avatar;
        $$('#reg-avatar-picker .avatar-option').forEach((b) => b.classList.toggle('selected', b === btn));
      });
    });

    $$('#prof-avatar-picker .avatar-option').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.profAvatar = btn.dataset.avatar;
        $$('#prof-avatar-picker .avatar-option').forEach((b) => b.classList.toggle('selected', b === btn));
      });
    });

    $('#login-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      $('#auth-error').classList.add('hidden');
      try {
        const res = await api('/api/auth/login', {
          method: 'POST',
          body: JSON.stringify({
            username: $('#login-username').value.trim(),
            password: $('#login-password').value
          })
        });
        saveAuthSession(res);
        showApp();
        await refreshAll();
      } catch (err) {
        $('#auth-error').textContent = err.message;
        $('#auth-error').classList.remove('hidden');
      }
    });

    $('#register-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      $('#auth-error').classList.add('hidden');
      try {
        const res = await api('/api/auth/register', {
          method: 'POST',
          body: JSON.stringify({
            username: $('#reg-username').value.trim(),
            displayName: $('#reg-display').value.trim(),
            password: $('#reg-password').value,
            avatarId: state.regAvatar
          })
        });
        saveAuthSession(res);
        showApp();
        await refreshAll();
        toast('🌸 Welcome to BlossomHeart!');
      } catch (err) {
        $('#auth-error').textContent = err.message;
        $('#auth-error').classList.remove('hidden');
      }
    });

    $('#demo-login-btn').addEventListener('click', async () => {
      try {
        const res = await api('/api/auth/demo', { method: 'POST', body: '{}' });
        saveAuthSession(res);
        showApp();
        await refreshAll();
        toast('✨ Signed in to Blossom Demo Account!');
      } catch (err) {
        $('#auth-error').textContent = err.message;
        $('#auth-error').classList.remove('hidden');
      }
    });

    $('#logout-btn').addEventListener('click', async () => {
      try { await api('/api/auth/logout', { method: 'POST', body: '{}' }); } catch {}
      state.token = '';
      localStorage.removeItem(TOKEN_KEY);
      showAuth();
    });

    // Navigation
    $$('.nav-item').forEach((btn) => {
      btn.addEventListener('click', () => switchView(btn.dataset.view));
    });
    $$('[data-jump]').forEach((btn) => {
      btn.addEventListener('click', () => switchView(btn.dataset.jump));
    });
    $('#mobile-menu-btn').addEventListener('click', () => $('#sidebar').classList.toggle('open'));

    // Hearts Toggle
    $('#toggle-hearts-btn').addEventListener('click', () => {
      state.heartsEnabled = !state.heartsEnabled;
      $('#floating-hearts').classList.toggle('hidden', !state.heartsEnabled);
      $('#toggle-hearts-btn').textContent = state.heartsEnabled ? '💗 Hearts On' : '🤍 Hearts Off';
    });

    // Quick Undo + Ctrl+Z
    async function triggerUndoLatest() {
      try {
        const res = await api('/api/undo/latest', { method: 'POST', body: '{}' });
        toast(`↩ Undid: ${res.summary || 'Last action'}`);
        await refreshAll();
      } catch (err) {
        toast(err.message);
      }
    }
    $('#quick-undo-btn').addEventListener('click', triggerUndoLatest);
    $('#undo-latest-page-btn').addEventListener('click', triggerUndoLatest);
    window.addEventListener('keydown', (e) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z'
          && !['INPUT', 'TEXTAREA'].includes(document.activeElement?.tagName)) {
        e.preventDefault();
        if (state.token) triggerUndoLatest();
      }
    });

    // Task Modals & Quick Add
    $('#open-new-task-btn').addEventListener('click', () => openTaskModal(null));
    $('#close-task-modal').addEventListener('click', () => $('#task-modal').classList.add('hidden'));
    $('#cancel-task-modal').addEventListener('click', () => $('#task-modal').classList.add('hidden'));

    $('#quick-task-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      try {
        await api('/api/tasks', {
          method: 'POST',
          body: JSON.stringify({
            title: $('#quick-title').value.trim(),
            priority: $('#quick-priority').value,
            category: $('#quick-category').value,
            dueDate: $('#quick-due').value
          })
        });
        $('#quick-title').value = '';
        toast('♥ Task saved to MySQL!');
        await refreshAll();
      } catch (err) {
        toast(err.message);
      }
    });

    $('#task-modal-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const id = $('#modal-task-id').value;
      const payload = {
        title: $('#modal-task-title').value.trim(),
        description: $('#modal-task-desc').value.trim(),
        priority: $('#modal-task-priority').value,
        status: $('#modal-task-status').value,
        category: $('#modal-task-category').value,
        dueDate: $('#modal-task-due').value,
        moodHeart: $('#modal-task-mood').value,
        isPinned: $('#modal-task-pin').checked
      };
      try {
        if (id) {
          await api(`/api/tasks/${id}`, { method: 'PUT', body: JSON.stringify(payload) });
          toast('✏️ Task updated!');
        } else {
          await api('/api/tasks', { method: 'POST', body: JSON.stringify(payload) });
          toast('♥ Task created!');
        }
        $('#task-modal').classList.add('hidden');
        await refreshAll();
      } catch (err) {
        toast(err.message);
      }
    });

    $('#task-search').addEventListener('input', renderTasks);
    $('#filter-priority').addEventListener('change', renderTasks);
    $('#filter-status').addEventListener('change', renderTasks);
    $('#filter-category').addEventListener('change', renderTasks);

    $('#overview-categories').addEventListener('click', (e) => {
      const btn = e.target.closest('[data-cat-jump]');
      if (!btn) return;
      $('#filter-category').value = btn.dataset.catJump;
      switchView('tasks');
      renderTasks();
    });

    $('#tasks-category-strip').addEventListener('click', (e) => {
      const btn = e.target.closest('[data-cat-filter]');
      if (!btn) return;
      $('#filter-category').value = btn.dataset.catFilter;
      renderTasks();
    });

    $('#overview-spotlight').addEventListener('click', handleTaskActionClick);
    $('#tasks-list').addEventListener('click', handleTaskActionClick);
    $('#view-priority').addEventListener('click', handleTaskActionClick);

    // Creative Vault Studio
    $$('.studio-tab').forEach((tab) => {
      tab.addEventListener('click', () => {
        const which = tab.dataset.studioTab;
        $$('.studio-tab').forEach((t) => t.classList.toggle('active', t === tab));
        $('#text-vault-form').classList.toggle('active', which === 'text');
        $('#image-vault-form').classList.toggle('active', which === 'image');
        $('#draw-vault-pane').classList.toggle('active', which === 'draw');
      });
    });

    $('#text-vault-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const taskIdRaw = $('#vault-text-task').value;
      try {
        await api('/api/vault', {
          method: 'POST',
          body: JSON.stringify({
            itemType: 'TEXT',
            title: $('#vault-text-title').value.trim(),
            textContent: $('#vault-text-content').value,
            colorTag: $('#vault-text-color').value,
            taskId: taskIdRaw ? Number(taskIdRaw) : null
          })
        });
        $('#vault-text-title').value = '';
        $('#vault-text-content').value = '';
        toast('📝 Text note saved to MySQL!');
        await refreshAll();
      } catch (err) {
        toast(err.message);
      }
    });

    const dropZone = $('#img-drop-zone');
    const fileInput = $('#vault-img-file');
    dropZone.addEventListener('click', () => fileInput.click());
    dropZone.addEventListener('dragover', (e) => { e.preventDefault(); dropZone.classList.add('dragover'); });
    dropZone.addEventListener('dragleave', () => dropZone.classList.remove('dragover'));
    dropZone.addEventListener('drop', (e) => {
      e.preventDefault();
      dropZone.classList.remove('dragover');
      if (e.dataTransfer.files[0]) handleImageFile(e.dataTransfer.files[0]);
    });
    fileInput.addEventListener('change', (e) => {
      if (e.target.files[0]) handleImageFile(e.target.files[0]);
    });

    $('#image-vault-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      if (!state.uploadedImageData) {
        toast('Please choose or drop an image first.');
        return;
      }
      const taskIdRaw = $('#vault-img-task').value;
      try {
        await api('/api/vault', {
          method: 'POST',
          body: JSON.stringify({
            itemType: 'IMAGE',
            title: $('#vault-img-title').value.trim(),
            textContent: $('#vault-img-caption').value.trim(),
            mediaData: state.uploadedImageData,
            colorTag: '#ffe4ec',
            taskId: taskIdRaw ? Number(taskIdRaw) : null
          })
        });
        state.uploadedImageData = null;
        $('#vault-img-title').value = '';
        $('#vault-img-caption').value = '';
        $('#vault-img-preview').classList.add('hidden');
        $('#img-drop-prompt').classList.remove('hidden');
        toast('🖼️ Image saved to MySQL!');
        await refreshAll();
      } catch (err) {
        toast(err.message);
      }
    });

    $('#vault-filter-type').addEventListener('change', renderVaultGallery);
    $('#vault-filter-task').addEventListener('change', renderVaultGallery);
    $('#vault-search').addEventListener('input', renderVaultGallery);

    document.addEventListener('click', async (e) => {
      const favBtn = e.target.closest('[data-vault-fav]');
      if (favBtn) {
        try {
          await api(`/api/vault/${favBtn.dataset.vaultFav}/favorite`, { method: 'POST', body: '{}' });
          await refreshAll();
        } catch (err) { toast(err.message); }
        return;
      }
      const delBtn = e.target.closest('[data-vault-del]');
      if (delBtn) {
        try {
          await api(`/api/vault/${delBtn.dataset.vaultDel}`, { method: 'DELETE' });
          toast('Item deleted (restorable in Undo History).');
          await refreshAll();
        } catch (err) { toast(err.message); }
        return;
      }
      const copyBtn = e.target.closest('[data-copy-text]');
      if (copyBtn) {
        const item = state.vault.find((v) => v.id === Number(copyBtn.dataset.copyText));
        if (item) {
          await navigator.clipboard.writeText(item.textContent || '');
          toast('📋 Copied text note!');
        }
        return;
      }
      const lbEl = e.target.closest('[data-lightbox]');
      if (lbEl) {
        const item = state.vault.find((v) => v.id === Number(lbEl.dataset.lightbox));
        if (item && item.mediaData) {
          $('#lightbox-title').textContent = item.title;
          $('#lightbox-img').src = item.mediaData;
          $('#lightbox-caption').textContent = item.textContent || '';
          $('#lightbox-download').href = item.mediaData;
          $('#lightbox-modal').classList.remove('hidden');
        }
      }
    });

    $('#close-lightbox').addEventListener('click', () => $('#lightbox-modal').classList.add('hidden'));

    // Undo list individual buttons
    $('#undo-list').addEventListener('click', async (e) => {
      const btn = e.target.closest('[data-undo-id]');
      if (!btn) return;
      try {
        const res = await api(`/api/undo/${btn.dataset.undoId}`, { method: 'POST', body: '{}' });
        toast(`↩ Restored: ${res.summary || 'Action undone'}`);
        await refreshAll();
      } catch (err) {
        toast(err.message);
      }
    });

    $('#clear-undo-btn').addEventListener('click', async () => {
      try {
        await api('/api/undo', { method: 'DELETE' });
        toast('Cleared undo history.');
        await refreshAll();
      } catch (err) { toast(err.message); }
    });

    // Focus Timer Controls
    $$('.preset-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        clearInterval(state.timer.intervalId);
        state.timer.running = false;
        const mins = Number(btn.dataset.mins);
        state.timer.totalSeconds = mins * 60;
        state.timer.remainingSeconds = mins * 60;
        $$('.preset-btn').forEach((b) => b.classList.toggle('active', b === btn));
        $('#timer-status-lbl').textContent = 'Ready to bloom';
        updateTimerDisplay();
      });
    });

    $('#timer-start-btn').addEventListener('click', () => {
      if (state.timer.running) return;
      state.timer.running = true;
      $('#timer-status-lbl').textContent = 'Focusing with love ♥';
      state.timer.intervalId = setInterval(async () => {
        if (state.timer.remainingSeconds > 0) {
          state.timer.remainingSeconds--;
          updateTimerDisplay();
        } else {
          clearInterval(state.timer.intervalId);
          state.timer.running = false;
          $('#timer-status-lbl').textContent = 'Session Complete! 🌸';
          await recordFocusSession(Math.round(state.timer.totalSeconds / 60));
        }
      }, 1000);
    });

    $('#timer-pause-btn').addEventListener('click', () => {
      clearInterval(state.timer.intervalId);
      state.timer.running = false;
      $('#timer-status-lbl').textContent = 'Paused';
    });

    $('#timer-reset-btn').addEventListener('click', () => {
      clearInterval(state.timer.intervalId);
      state.timer.running = false;
      state.timer.remainingSeconds = state.timer.totalSeconds;
      $('#timer-status-lbl').textContent = 'Ready to bloom';
      updateTimerDisplay();
    });

    $('#timer-complete-btn').addEventListener('click', async () => {
      const elapsedMins = Math.max(1, Math.round((state.timer.totalSeconds - state.timer.remainingSeconds) / 60) || Math.round(state.timer.totalSeconds / 60));
      await recordFocusSession(elapsedMins);
    });

    // Profile Form
    $('#profile-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      try {
        await api('/api/auth/profile', {
          method: 'PUT',
          body: JSON.stringify({
            displayName: $('#prof-display-name').value.trim(),
            dailyGoal: Number($('#prof-daily-goal').value),
            affirmation: $('#prof-affirmation').value.trim(),
            themeAccent: $('#prof-theme').value,
            avatarId: state.profAvatar
          })
        });
        toast('🌸 Profile & pink theme updated!');
        await refreshAll();
      } catch (err) {
        toast(err.message);
      }
    });
  }

  // BOOTSTRAP
  initFloatingHearts();
  initDrawingCanvas();
  updateTimerDisplay();
  bindEvents();
  checkHealth();
  bootSession();
})();
