/* Living photos: wallpapers from NASA (Earth from orbit), Bing and Windows Spotlight (photographs of places)
 * and Apple's aerial videos, weighted towards nature, landscape and
 * architecture, refreshed daily. Off until the owner turns it on in
 * Settings > Background.
 *
 * Loaded after assets/wallpapers/catalog.js and before main.js (see
 * tools/sync-upstream.sh). It appends the downloaded set to upstream's own
 * window.CleanFrameWallpapers, so main.js treats each photo as an ordinary
 * wallpaper: the picker, rotation, materials and ink all work unchanged. The
 * images are served by LivingPathHandler.kt; this page never fetches from the
 * internet itself.
 *
 * ES5, to match upstream.
 */
(function () {
  'use strict';

  var bridge = window.CleanFrameNative || null;
  var APPLY_KEY = 'cleanframe.living.apply';

  function parse(raw, fallback) {
    try { return raw ? JSON.parse(raw) : fallback; } catch (e) { return fallback; }
  }
  function has(name) { return !!(bridge && typeof bridge[name] === 'function'); }

  var loadedRaw = has('livingCatalog') ? String(bridge.livingCatalog() || '[]') : '[]';
  var living = parse(loadedRaw, []).filter(function (w) { return w && /^living-\d{1,2}$/.test(w.id); });

  var walls = window.CleanFrameWallpapers = window.CleanFrameWallpapers || [];
  living.forEach(function (w) { walls.push(w); });

  function status() {
    var s = has('livingStatus') ? parse(bridge.livingStatus(), {}) : {};
    return {
      available: has('livingStatus'),
      enabled: !!s.enabled, busy: !!s.busy, held: !!s.held, count: s.count || 0,
      updated: s.updated || 0, error: s.error || '',
      aerials: s.aerials || { total: 0, ready: 0, downloading: false, percent: 0, error: '' }
    };
  }

  function when(ms) {
    var d = new Date(ms), today = new Date(), y = new Date();
    y.setDate(today.getDate() - 1);
    if (d.toDateString() === today.toDateString()) return 'today';
    if (d.toDateString() === y.toDateString()) return 'yesterday';
    return d.toLocaleDateString(undefined, { month: 'short', day: 'numeric' });
  }

  window.CleanFrameLiving = {
    available: function () { return status().available; },
    status: status,
    label: function () { return status().enabled ? 'On' : 'Off'; },
    describe: function () {
      var s = status();
      if (!s.enabled) return 'New photos and aerials daily. Uses internet.';
      if (s.busy) return 'Fetching today’s photos…';
      if (s.error && !s.count) return s.error;
      if (s.count && !living.length) return s.count + ' photos ready. Go Home to see them.';
      var a = s.aerials;
      if (s.count && a.downloading) return 'Saving aerials to the TV: ' + (a.ready + 1) + ' of ' + a.total + ', ' + a.percent + '%';
      if (s.count && a.error && a.ready < a.total) return a.error;
      if (s.count && s.held) return s.count + ' in Wallpaper, kept as is' + (a.total && a.ready === a.total ? '. Aerials saved.' : '.');
      if (s.count) return s.count + ' in Wallpaper, updated ' + when(s.updated) + (a.total && a.ready === a.total ? '. Aerials saved.' : '.');
      return s.error || 'Waiting for the first photos…';
    },
    /* No remote hint: this row sits low enough that the hint would overlap it,
       and its On/Off label already says what OK does. */
    hint: function () { return ''; },
    toggle: function () {
      if (!has('setLiving')) return;
      var on = !status().enabled;
      try {
        if (on) window.localStorage.setItem(APPLY_KEY, '1');
        else window.localStorage.removeItem(APPLY_KEY);
      } catch (e) { /* storage unavailable: the first photo just isn't auto-applied */ }
      bridge.setLiving(on);
    }
  };

  /* ---------------------------------------------------------------------
     Aerials and captions. An aerial plays natively on a surface *under* the
     WebView (AerialPlayer.kt); once its first frame is up, the page fades its
     still frame out and clears its own background so the video shows behind
     the tiles. Every Living wallpaper gets a quiet caption bottom right on
     Home: title, place, and the photographer or collection.
     --------------------------------------------------------------------- */
  var byId = {};
  living.forEach(function (w) { byId[w.id] = w; });
  var videoId = '', caption = null;

  var css = document.createElement('style');
  css.textContent =
    'html.living-video,html.living-video body,html.living-video .stage,html.living-video .stage .scene{background:transparent!important}' +
    '.stage .photo{transition:opacity .9s ease}' +
    'html.living-video .stage .photo{opacity:0}' +
    '.living-caption{position:absolute;right:96px;bottom:30px;width:1000px;text-align:right;color:var(--br-ink,#f6f1e7);' +
      'text-shadow:var(--br-shadow);opacity:0;transition:opacity .6s ease;pointer-events:none}' +
    '.living-caption.is-on{opacity:1}' +
    '.stage:not(.at-home) .living-caption,.stage:not(.l-dock) .living-caption,.stage:not(.bg-photo) .living-caption{opacity:0}' +
    '.living-caption p{margin:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}' +
    '.living-caption b{font-size:16px;font-weight:600}' +
    '.living-caption span{font-size:15px;opacity:.86}' +
    '.living-caption small{display:block;font-size:12px;line-height:1.3;opacity:.64;margin-top:2px}';
  document.head.appendChild(css);

  function text(tag, value) {
    var el = document.createElement(tag); el.textContent = value; return el;
  }
  function setCaption(w) {
    var stage = document.getElementById('stage');
    if (!stage) return;
    if (!caption) { caption = document.createElement('div'); caption.className = 'living-caption'; caption.setAttribute('aria-hidden', 'true'); }
    if (caption.parentNode !== stage) stage.appendChild(caption);
    while (caption.firstChild) caption.removeChild(caption.firstChild);
    if (!w) { caption.className = 'living-caption'; return; }
    /* One line of title and place, a smaller line of credit: kept low, below
       the focused app's name, which follows the focused tile. */
    var line = document.createElement('p');
    line.appendChild(text('b', w.name));
    if (w.place && w.place !== w.name) line.appendChild(text('span', '  ·  ' + w.place));
    caption.appendChild(line);
    if (w.credit) caption.appendChild(text('small', w.credit));
    caption.className = 'living-caption is-on';
  }
  function setVideo(on) {
    var root = document.documentElement;
    root.className = root.className.replace(/(^|\s)living-video(?=\s|$)/g, '') + (on ? ' living-video' : '');
  }

  /* main.js (patched) calls this whenever a wallpaper is installed. */
  window.__cleanframeShown = function (look, previewOnly) {
    if (previewOnly || !look) return;
    var w = look.bg === 'photo' ? byId[look.wall] || null : null;
    var id = w && w.video ? w.id : '';
    setCaption(w);
    if (id !== videoId) {
      setVideo(false);
      videoId = id;
      if (has('setBackdrop')) bridge.setBackdrop(id);
    }
  };
  /* AerialPlayer calls this when the first frame is up, or playback stops. */
  window.__cleanframeVideo = function (playing) { setVideo(!!playing && !!videoId); };

  /* Called by HomeActivity when the set starts or finishes fetching, changes
     or is removed. A new set needs a page reload, since main.js reads the
     wallpaper list once; wait until Home is showing so a menu never vanishes
     under the remote. Otherwise just redraw the Settings row. */
  var reloadQueued = false;
  function atHome() {
    var qa = window.ShoreQA;
    try { return !qa || !qa.where || qa.where().view === 'home'; } catch (e) { return true; }
  }
  function reloadWhenHome() {
    if (atHome() && !document.hidden) { window.location.reload(); return; }
    setTimeout(reloadWhenHome, 1500);
  }
  window.__cleanframeLivingChanged = function () {
    var s = status(), raw = has('livingCatalog') ? String(bridge.livingCatalog() || '[]') : '[]';
    if (!s.busy && raw !== loadedRaw) {
      if (!reloadQueued) { reloadQueued = true; reloadWhenHome(); }
      return;
    }
    if (typeof window.__cleanframeAfter === 'function') window.__cleanframeAfter();
  };

  /* First set after turning the feature on: show the first photo straight away. */
  window.addEventListener('load', function () {
    var apply = false;
    try { apply = window.localStorage.getItem(APPLY_KEY) === '1'; } catch (e) { apply = false; }
    if (!apply || !living.length || !window.ShoreQA || !window.ShoreQA.look) return;
    try {
      window.localStorage.removeItem(APPLY_KEY);
      /* Start on an aerial if there is one, and alternate aerial and photo
         every 30 seconds. Both stay ordinary settings the owner can change. */
      var first = living.filter(function (w) { return w.video; })[0] || living[0];
      window.ShoreQA.look({ bg: 'photo', wall: first.id });
      var tries = 0;
      (function rotate() {
        if (window.ShoreQA.ready() && window.ShoreQA.state().wall === first.id) {
          if (typeof window.__cleanframeRotation === 'function') window.__cleanframeRotation('30s');
        } else if (++tries < 100) setTimeout(rotate, 100);
      }());
    } catch (e) { /* leave the owner's wallpaper as it was */ }
  });
}());
