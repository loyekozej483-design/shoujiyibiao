/* 点晴仪表 · 主题包演示脚本（纯展示）
 * 仅包含：主题/壁纸切换（晴空/樱云/极光 + 自定义配色/动态效果/明暗/本地背景图）、
 * 页签切换、示例浮层与轻量交互。
 * 不含任何 App 核心逻辑：无原生桥、无 BLE、无云端/账号、无旧 App 代码、无 3D 引擎/车模。
 */
(function () {
  'use strict';
  var $ = function (id) { return document.getElementById(id); };
  var body = document.body;
  var notifyTimer = 0;
  function notify(msg) {
    var t = $('toast');
    if (!t) return;
    t.textContent = msg;
    t.classList.add('show');
    clearTimeout(notifyTimer);
    notifyTimer = setTimeout(function () { t.classList.remove('show'); }, 1900);
  }

  // ===== 颜色工具（仅用于自定义主题调色） =====
  function safeHex(v) { return (typeof v === 'string' && /^#[0-9a-f]{6}$/i.test(v)) ? v.toLowerCase() : null; }
  function hexToRgb(hex) { var h = safeHex(hex) || '#000000'; var n = parseInt(h.slice(1), 16); return [(n >> 16) & 255, (n >> 8) & 255, n & 255]; }
  function rgbToHex(r, g, b) { function p(v) { v = Math.max(0, Math.min(255, Math.round(v))); return (v < 16 ? '0' : '') + v.toString(16); } return '#' + p(r) + p(g) + p(b); }
  function luma(hex) { var c = hexToRgb(hex); return (0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]) / 255; }
  function relLum(hex) { var c = hexToRgb(hex).map(function (v) { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); }); return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]; }
  function mixHex(a, b, t) { var A = hexToRgb(a), B = hexToRgb(b); return rgbToHex(A[0] + (B[0] - A[0]) * t, A[1] + (B[1] - A[1]) * t, A[2] + (B[2] - A[2]) * t); }
  function shadeHex(hex, f) { var c = hexToRgb(hex); return rgbToHex(c[0] * f, c[1] * f, c[2] * f); }
  function rgbaHex(hex, a) { var c = hexToRgb(hex); return 'rgba(' + c[0] + ',' + c[1] + ',' + c[2] + ',' + a + ')'; }

  // ===== 主题状态 =====
  var DEFAULT_ACCENT = '#2e4a6c', DEFAULT_ACCENT_DEEP = '#172838';
  var BUILTIN = [
    { id: 'sky', name: '晴空', desc: '参考图浅蓝' },
    { id: 'sakura', name: '樱云', desc: '花瓣动态' },
    { id: 'aurora', name: '极光', desc: '极光星点' }
  ];
  var ORN_BY_THEME = { sky: 'none', sakura: 'petal', aurora: 'aurora' };
  var DEFAULT_CUSTOM = { top: '#f7d9e7', bottom: '#dbe7fb', glow: '#ffd0e6', accent: DEFAULT_ACCENT, effect: 'petal', ui: 'auto', image: '', imageLum: 0.5 };
  var LS_KEY = 'nxt_theme_kit_v1';
  var theme = { current: 'sky', custom: JSON.parse(JSON.stringify(DEFAULT_CUSTOM)) };

  function themeName(id) { if (id === 'custom') return '自定义'; for (var i = 0; i < BUILTIN.length; i++) if (BUILTIN[i].id === id) return BUILTIN[i].name; return '晴空'; }
  function copyCustom(c) { return { top: c.top, bottom: c.bottom, glow: c.glow, accent: c.accent, effect: c.effect, ui: c.ui, image: c.image, imageLum: c.imageLum }; }
  function loadTheme() {
    try {
      var raw = localStorage.getItem(LS_KEY);
      if (!raw) return;
      var o = JSON.parse(raw);
      if (o && typeof o === 'object') {
        if (['sky', 'sakura', 'aurora', 'custom'].indexOf(o.current) >= 0) theme.current = o.current;
        if (o.custom && typeof o.custom === 'object') {
          var c = copyCustom(DEFAULT_CUSTOM);
          Object.keys(c).forEach(function (k) { if (o.custom[k] !== undefined) c[k] = o.custom[k]; });
          theme.custom = c;
        }
      }
    } catch (e) {}
  }
  function saveTheme() { try { localStorage.setItem(LS_KEY, JSON.stringify({ current: theme.current, custom: theme.custom })); } catch (e) {} }

  function customUiDark() {
    var c = theme.custom;
    if (c.ui === 'dark') return true;
    if (c.ui === 'light') return false;
    if (c.image && typeof c.imageLum === 'number') return c.imageLum < 0.5;
    return ((luma(c.top) + luma(c.bottom)) / 2) < 0.43;
  }
  function setAccentVars(accent, uiDark) {
    var a = safeHex(accent) || DEFAULT_ACCENT;
    var deep = a === DEFAULT_ACCENT ? DEFAULT_ACCENT_DEEP : shadeHex(a, 0.55);
    var ui = a;
    if (uiDark && relLum(a) < 0.16) ui = mixHex(a, '#ffffff', 0.38);
    var ink = relLum(ui) > 0.5 ? '#0b1420' : '#ffffff';
    body.style.setProperty('--accent', a);
    body.style.setProperty('--accent-deep', deep);
    body.style.setProperty('--accent-ui', ui);
    body.style.setProperty('--accent-ink', ink);
    body.style.setProperty('--accent-soft', rgbaHex(a, 0.16));
  }
  function seedOrnaments() {
    var box = $('ornaments');
    if (!box || box.childElementCount) return;
    for (var i = 0; i < 9; i++) {
      var p = document.createElement('i');
      p.className = 'orn petal';
      p.style.left = (4 + Math.random() * 92).toFixed(1) + '%';
      p.style.top = (-18 - Math.random() * 26).toFixed(1) + 'vh';
      p.style.setProperty('--drift', (-70 + Math.random() * 140).toFixed(0) + 'px');
      p.style.setProperty('--dur', (13 + Math.random() * 10).toFixed(1) + 's');
      p.style.setProperty('--delay', (-Math.random() * 20).toFixed(1) + 's');
      p.style.transform = 'scale(' + (0.72 + Math.random() * 0.8).toFixed(2) + ')';
      box.appendChild(p);
    }
    for (var j = 0; j < 12; j++) {
      var st = document.createElement('i');
      st.className = 'orn star';
      st.style.left = (4 + Math.random() * 92).toFixed(1) + '%';
      st.style.top = (5 + Math.random() * 62).toFixed(1) + '%';
      st.style.setProperty('--dur', (2.6 + Math.random() * 4.2).toFixed(1) + 's');
      st.style.setProperty('--delay', (-Math.random() * 6).toFixed(1) + 's');
      var sz = 5 + Math.random() * 5;
      st.style.width = sz.toFixed(1) + 'px';
      st.style.height = sz.toFixed(1) + 'px';
      box.appendChild(st);
    }
  }
  function applyTheme() {
    var c = theme.custom;
    var cur = theme.current;
    var isCustom = cur === 'custom';
    var isBuiltin = !isCustom && (cur === 'sky' || cur === 'sakura' || cur === 'aurora');
    if (!isCustom && !isBuiltin) { cur = 'sky'; theme.current = 'sky'; isBuiltin = true; }
    var uiDark = isCustom && customUiDark();
    body.setAttribute('data-ui', uiDark ? 'dark' : 'light');
    body.style.setProperty('--ct-top', safeHex(c.top) || DEFAULT_CUSTOM.top);
    body.style.setProperty('--ct-bottom', safeHex(c.bottom) || DEFAULT_CUSTOM.bottom);
    body.style.setProperty('--ct-glow', safeHex(c.glow) || DEFAULT_CUSTOM.glow);
    var wallImage = $('wallImage');
    if (isCustom) {
      body.setAttribute('data-wall', 'custom');
      body.setAttribute('data-orn', c.effect || 'none');
      if (c.image) {
        body.classList.add('has-wall-image');
        if (wallImage) wallImage.style.backgroundImage = 'url("' + c.image + '")';
      } else {
        body.classList.remove('has-wall-image');
        if (wallImage) wallImage.style.backgroundImage = '';
      }
      setAccentVars(c.accent, uiDark);
    } else {
      body.setAttribute('data-wall', cur);
      body.setAttribute('data-orn', ORN_BY_THEME[cur] || 'none');
      body.classList.remove('has-wall-image');
      if (wallImage) wallImage.style.backgroundImage = '';
      setAccentVars(DEFAULT_ACCENT, false);
    }
    var btn = $('wallBtn');
    if (btn) {
      var tip = '主题与壁纸（当前：' + themeName(cur) + '）';
      btn.setAttribute('title', tip);
      btn.setAttribute('aria-label', tip);
    }
    updateThemeCards();
    syncCustom();
  }
  function buildThemeCards() {
    var grid = $('themeGrid');
    if (!grid) return;
    grid.textContent = '';
    BUILTIN.concat([{ id: 'custom', name: '自定义', desc: '调色 / 本地图片' }]).forEach(function (t) {
      var btn = document.createElement('button');
      btn.type = 'button'; btn.className = 'theme-card';
      btn.setAttribute('data-theme', t.id); btn.setAttribute('aria-pressed', 'false');
      var pv = document.createElement('div');
      pv.className = 'theme-preview'; pv.setAttribute('data-preview', t.id);
      var b = document.createElement('b'); b.textContent = t.name;
      var small = document.createElement('small'); small.textContent = t.desc;
      var check = document.createElement('span'); check.className = 'theme-check'; check.setAttribute('aria-hidden', 'true'); check.textContent = '✓';
      btn.appendChild(pv); btn.appendChild(b); btn.appendChild(small); btn.appendChild(check);
      btn.addEventListener('click', function () { chooseTheme(t.id); });
      grid.appendChild(btn);
    });
  }
  function updateThemeCards() {
    var grid = $('themeGrid'); if (!grid) return;
    var nodes = grid.querySelectorAll('.theme-card');
    for (var i = 0; i < nodes.length; i++) {
      var on = nodes[i].getAttribute('data-theme') === theme.current;
      nodes[i].classList.toggle('is-active', on);
      nodes[i].setAttribute('aria-pressed', on ? 'true' : 'false');
    }
  }
  function syncCustom() {
    var c = theme.custom;
    [['ctTop', 'top'], ['ctBottom', 'bottom'], ['ctGlow', 'glow'], ['ctAccent', 'accent']].forEach(function (p) {
      var el = $(p[0]);
      if (el && document.activeElement !== el) el.value = safeHex(c[p[1]]) || DEFAULT_CUSTOM[p[1]];
    });
    var eff = $('ctEffect');
    if (eff) Array.prototype.forEach.call(eff.querySelectorAll('button'), function (b) { b.classList.toggle('is-active', b.getAttribute('data-effect') === c.effect); });
    var uib = $('ctUi');
    if (uib) Array.prototype.forEach.call(uib.querySelectorAll('button'), function (b) { b.classList.toggle('is-active', b.getAttribute('data-ui') === c.ui); });
    var panel = $('customPanel'); if (panel) panel.hidden = theme.current !== 'custom';
    var note = $('ctImageNote'); if (note) note.textContent = c.image ? '已应用本地图片（仅保存在本机）' : '未选择本地图片';
    var clear = $('ctImageClear'); if (clear) clear.hidden = !c.image;
    var prev = document.querySelector('.theme-preview[data-preview="custom"]');
    if (prev) { prev.style.backgroundImage = c.image ? 'url("' + c.image + '")' : ''; prev.style.backgroundSize = 'cover'; prev.style.backgroundPosition = 'center'; }
  }
  function chooseTheme(id) {
    if (['sky', 'sakura', 'aurora', 'custom'].indexOf(id) < 0) return;
    theme.current = id; applyTheme(); saveTheme();
    notify('主题 · ' + themeName(id));
  }

  // ===== 主题面板开合 =====
  var sheetTimers = {};
  function openTheme() {
    var sh = $('themeSheet'), m = $('themeMask');
    if (!sh) return;
    updateThemeCards(); syncCustom();
    clearTimeout(sheetTimers.theme);
    sh.hidden = false; if (m) m.hidden = false;
    requestAnimationFrame(function () { requestAnimationFrame(function () { sh.classList.add('open'); }); });
  }
  function closeTheme() {
    var sh = $('themeSheet'), m = $('themeMask');
    if (!sh || sh.hidden) return;
    sh.classList.remove('open');
    if (m) m.hidden = true;
    clearTimeout(sheetTimers.theme);
    sheetTimers.theme = setTimeout(function () { sh.hidden = true; }, 310);
  }

  // ===== 示例浮层（胎压 / GPS） =====
  var INFO = {
    front: { title: '前轮胎压', rows: [['胎压', '1.64', 'bar'], ['胎温', '8', '°C'], ['状态', '正常', ''], ['参考', '1.6–1.8 bar', '']] },
    rear: { title: '后轮胎压', rows: [['胎压', '2.04', 'bar'], ['胎温', '8', '°C'], ['状态', '正常', ''], ['参考', '1.9–2.2 bar', '']] },
    gps: { title: 'GPS / 北斗', rows: [['卫星', '12', '颗'], ['信号', '26', ''], ['定位', '已定位', ''], ['来源', '示例数据', '']] }
  };
  function openInfo(type) {
    var d = INFO[type]; if (!d) return;
    var sh = $('sheet'), m = $('sheetMask');
    if (!sh) return;
    if ($('sheetTitle')) $('sheetTitle').textContent = d.title;
    var rows = $('sheetRows');
    if (rows) {
      rows.innerHTML = '';
      d.rows.forEach(function (r) {
        var row = document.createElement('div'); row.className = 'sheet-row';
        var sp = document.createElement('span'); sp.textContent = r[0];
        var b = document.createElement('b'); b.textContent = r[1];
        if (r[2]) { var sm = document.createElement('small'); sm.textContent = r[2]; b.appendChild(sm); }
        row.appendChild(sp); row.appendChild(b); rows.appendChild(row);
      });
    }
    if ($('sheetNote')) $('sheetNote').textContent = '示例数据（主题演示）';
    clearTimeout(sheetTimers.info);
    sh.hidden = false; if (m) m.hidden = false;
    requestAnimationFrame(function () { requestAnimationFrame(function () { sh.classList.add('open'); }); });
  }
  function closeInfo() {
    var sh = $('sheet'), m = $('sheetMask');
    if (!sh || sh.hidden) return;
    sh.classList.remove('open');
    if (m) m.hidden = true;
    clearTimeout(sheetTimers.info);
    sheetTimers.info = setTimeout(function () { sh.hidden = true; }, 310);
  }

  // ===== 页签 =====
  var NAV_KEY = { '车辆': 'vehicle', '电池': 'battery', '骑行': 'ride', '云端': 'cloud', '我的': 'me' };
  function setTab(page) {
    var app = $('app'); if (!app) return;
    page = NAV_KEY[page] || page;
    app.setAttribute('data-pg-tab', page);
    var items = document.querySelectorAll('.nav-item');
    for (var i = 0; i < items.length; i++) { var dp = items[i].getAttribute('data-page'); items[i].classList.toggle('is-active', (NAV_KEY[dp] || dp) === page); }
    var panel = document.querySelector('.pg-panel[data-pg-panel="' + page + '"]');
    if (panel && panel.scrollTo) { try { panel.scrollTo(0, 0); } catch (e) {} }
  }

  // ===== 事件绑定 =====
  function bindEvents() {
    // 导航
    Array.prototype.forEach.call(document.querySelectorAll('.nav-item'), function (b) {
      b.addEventListener('click', function () { setTab(b.getAttribute('data-page')); });
    });
    // 顶栏
    var wb = $('wallBtn'); if (wb) wb.addEventListener('click', openTheme);
    var tc = $('themeClose'); if (tc) tc.addEventListener('click', closeTheme);
    var tm = $('themeMask'); if (tm) tm.addEventListener('click', closeTheme);
    ['btBtn', 'bellBtn', 'findBtn', 'seatBtn'].forEach(function (id) {
      var el = $(id);
      if (el) el.addEventListener('click', function () { notify('主题演示：该操作在完整版 App 中提供'); });
    });
    var nc = $('noticeClose');
    if (nc) nc.addEventListener('click', function () { var n = $('notice'); if (n) n.hidden = true; });
    // 胎压 / GPS 浮层
    var tf = $('tireFrontSmall'); if (tf) tf.addEventListener('click', function () { openInfo('front'); });
    var tr = $('tireRearSmall'); if (tr) tr.addEventListener('click', function () { openInfo('rear'); });
    var gc = $('gpsChip'); if (gc) gc.addEventListener('click', function () { openInfo('gps'); });
    var sc2 = $('sheetClose'); if (sc2) sc2.addEventListener('click', closeInfo);
    var sm = $('sheetMask'); if (sm) sm.addEventListener('click', closeInfo);
    // 车控与连接浮层在主题包中不提供；蓝牙图标仅提示
    // 主题卡片 & 自定义控件
    ['ctTop', 'ctBottom', 'ctGlow', 'ctAccent'].forEach(function (id) {
      var el = $(id);
      if (el) el.addEventListener('input', function () {
        var key = { ctTop: 'top', ctBottom: 'bottom', ctGlow: 'glow', ctAccent: 'accent' }[id];
        theme.custom[key] = safeHex(el.value) || DEFAULT_CUSTOM[key];
        if (theme.current !== 'custom') theme.current = 'custom';
        applyTheme(); saveTheme();
      });
    });
    var eff = $('ctEffect');
    if (eff) Array.prototype.forEach.call(eff.querySelectorAll('button'), function (b) {
      b.addEventListener('click', function () {
        theme.custom.effect = b.getAttribute('data-effect') || 'none';
        if (theme.current !== 'custom') theme.current = 'custom';
        applyTheme(); saveTheme();
      });
    });
    var uib = $('ctUi');
    if (uib) Array.prototype.forEach.call(uib.querySelectorAll('button'), function (b) {
      b.addEventListener('click', function () {
        theme.custom.ui = b.getAttribute('data-ui') || 'auto';
        if (theme.current !== 'custom') theme.current = 'custom';
        applyTheme(); saveTheme();
      });
    });
    var imgIn = $('ctImage');
    if (imgIn) imgIn.addEventListener('change', function () {
      var file = imgIn.files && imgIn.files[0];
      if (!file) return;
      if (!/^image\//i.test(file.type || '')) { notify('请选择图片文件'); return; }
      if (file.size > 20 * 1024 * 1024) { notify('图片过大（>20MB），请换一张'); return; }
      var reader = new FileReader();
      reader.onload = function () {
        var img = new Image();
        img.onload = function () {
          try {
            var w0 = img.naturalWidth || img.width, h0 = img.naturalHeight || img.height;
            var max = 1600;
            var sc = Math.min(1, max / Math.max(w0, h0));
            var cw = Math.max(1, Math.round(w0 * sc)), ch = Math.max(1, Math.round(h0 * sc));
            var cv = document.createElement('canvas'); cv.width = cw; cv.height = ch;
            var ctx = cv.getContext('2d'); ctx.drawImage(img, 0, 0, cw, ch);
            var s = document.createElement('canvas'); s.width = 32; s.height = 32;
            var sx = s.getContext('2d'); sx.drawImage(cv, 0, 0, 32, 32);
            var d = sx.getImageData(0, 0, 32, 32).data, sum = 0, n = 0;
            for (var i = 0; i < d.length; i += 4) { sum += (0.2126 * d[i] + 0.7152 * d[i + 1] + 0.0722 * d[i + 2]) / 255; n++; }
            theme.custom.image = cv.toDataURL('image/jpeg', 0.82);
            theme.custom.imageLum = n ? sum / n : 0.5;
            if (theme.current !== 'custom') theme.current = 'custom';
            applyTheme(); saveTheme();
            notify('已应用本地背景图（仅保存在本机）');
          } catch (e) { notify('图片处理失败'); }
        };
        img.onerror = function () { notify('图片格式暂不支持'); };
        img.src = reader.result;
      };
      reader.onerror = function () { notify('图片读取失败'); };
      reader.readAsDataURL(file);
    });
    var clr = $('ctImageClear');
    if (clr) clr.addEventListener('click', function () {
      theme.custom.image = ''; theme.custom.imageLum = 0.5;
      if (theme.current !== 'custom') theme.current = 'custom';
      applyTheme(); saveTheme(); notify('已清除本地背景图');
    });
    var applyBtn = $('ctApply');
    if (applyBtn) applyBtn.addEventListener('click', function () { theme.current = 'custom'; applyTheme(); saveTheme(); notify('已应用自定义主题'); });
    // 通用交互（仅演示样式：开关 / 选项 / 页签跳转 / 其它按钮提示）
    document.addEventListener('click', function (e) {
      var t = e.target;
      if (!t || !t.closest) return;
      // 开关（设置项）
      var sw = t.closest('.pg-switch');
      if (sw && !sw.disabled) {
        if (sw.closest('#pgCtlSheet')) return;
        var on = !sw.classList.contains('is-on');
        sw.classList.toggle('is-on', on);
        sw.setAttribute('aria-checked', on ? 'true' : 'false');
        return;
      }
      var ch = t.closest('.pg-choice');
      if (ch && !ch.disabled) {
        var group = ch.parentNode;
        if (group && group.querySelectorAll) Array.prototype.forEach.call(group.querySelectorAll('.pg-choice'), function (x) { x.classList.remove('is-on'); });
        ch.classList.add('is-on');
        return;
      }
      var act = t.closest('[data-pg-act]');
      if (act) {
        var a = act.getAttribute('data-pg-act');
        if (a === 'goto') { setTab(act.getAttribute('data-tab')); return; }
        if (a === 'vehicle') {
          Array.prototype.forEach.call(document.querySelectorAll('.pg-vehicle'), function (v) { v.classList.remove('is-current'); });
          var row = act.closest('.pg-vehicle'); if (row) row.classList.add('is-current');
          notify('示例：已切换车辆');
          return;
        }
        notify('主题演示：该操作在完整版 App 中提供');
      }
    });
    document.addEventListener('keydown', function (e) {
      if (e && (e.key === 'Escape' || e.keyCode === 27)) {
        var ts = $('themeSheet');
        if (ts && !ts.hidden) closeTheme();
        var sh = $('sheet');
        if (sh && !sh.hidden) closeInfo();
          }
    });
  }

  function boot() {
    loadTheme();
    seedOrnaments();
    buildThemeCards();
    applyTheme();
    bindEvents();
    body.classList.add('theme-kit');
    var ld = $('loading'); if (ld) ld.classList.add('hide');
    setTab('vehicle');
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot);
  else boot();
})();
