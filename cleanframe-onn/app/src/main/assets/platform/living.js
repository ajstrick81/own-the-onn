/* Living photos: wallpapers from the Cleveland Museum of Art (CC0 paintings)
 * and NASA (Earth from orbit), weighted towards nature, landscape and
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
      enabled: !!s.enabled, busy: !!s.busy, count: s.count || 0,
      updated: s.updated || 0, error: s.error || ''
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
      if (!s.enabled) return 'Museum and NASA photos daily. Uses internet.';
      if (s.busy) return 'Fetching today’s photos…';
      if (s.error && !s.count) return s.error;
      if (s.count && !living.length) return s.count + ' photos ready. Go Home to see them.';
      if (s.count) return s.count + ' photos in Wallpaper, updated ' + when(s.updated) + '.';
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
      window.ShoreQA.look({ bg: 'photo', wall: living[0].id });
    } catch (e) { /* leave the owner's wallpaper as it was */ }
  });
}());
