#!/usr/bin/env perl
# The port's edits to upstream's main.js: lift the nine-app Home limit, let
# HOME return to the home stage, add the Living photos switch, and relabel
# "Samsung Home" as Google TV.
#
# This is the one place the port edits upstream's main.js instead of using it
# verbatim. Upstream caps Home at 9 because the "Apps on Home" editor draws the
# Home column as a fixed, non-scrolling list that holds exactly nine rows. The
# dock and the list layout already scroll at any length. So this raises the cap
# and teaches the editor's Home column to scroll with the focused row.
#
# Every replacement must match exactly once. If upstream changes any of these
# lines the script dies, and sync-upstream.sh fails, rather than shipping a
# half-patched UI.
#
# Usage:  tools/patch-main.pl path/to/main.js
use strict;
use warnings;

my $HOME_CAP = 24;

my $path = shift or die "usage: patch-main.pl path/to/main.js\n";
open(my $in, '<:raw', $path) or die "cannot read $path: $!\n";
my $src = do { local $/; <$in> };
close($in);

sub swap {
    my ($what, $old, $new) = @_;
    my $count = () = $src =~ /\Q$old\E/g;
    die "patch-main: '$what' matched $count times, expected 1. Upstream changed; review before patching.\n"
        unless $count == 1;
    $src =~ s/\Q$old\E/$new/;
}

swap('cap',
    q{var CAP = 9, SCRIM_Y},
    qq{var CAP = $HOME_CAP, SCRIM_Y});

swap('full message',
    q{var FULL = 'Home holds nine apps. Remove one first.'},
    q{var FULL = 'Home holds ' + CAP + ' apps. Remove one first.'});

# Scroll offset for the editor's Home column, kept on the view state as hTop.
swap('editor break',
    q{el['break'].className = 'ed-order-break' + (H.length > editorCut() ? ' is-on' : '');},
    q{var hTop = t.hTop || 0, hY = editorHomeY(clamp(f.i, 0, Math.max(0, H.length - 1)));}
    . q{ if (f.zone === 'home' || t.lifted) { if (hY < hTop) hTop = hY - (f.i === editorCut() ? 24 : 0); if (hY + 72 > hTop + ED_VIEW) hTop = hY + 72 - ED_VIEW; }}
    . q{ hTop = clamp(hTop, 0, Math.max(0, editorHomeY(H.length - 1) + 72 - ED_VIEW)); t.hTop = hTop;}
    . q{ el['break'].className = 'ed-order-break' + (H.length > editorCut() && editorCut() * ED_ROW >= hTop ? ' is-on' : '');});

swap('editor break top',
    q{el['break'].style.top = (264 + editorCut() * ED_ROW) + 'px';},
    q{el['break'].style.top = (264 + editorCut() * ED_ROW - hTop) + 'px';});

swap('editor row position',
    q{row.style.transform = 'translate3d(' + (lifted ? 16 : 0) + 'px,' + editorHomeY(i) + 'px,0)';},
    q{row.style.transform = 'translate3d(' + (lifted ? 16 : 0) + 'px,' + (editorHomeY(i) - hTop) + 'px,0)';}
    . q{ row.style.visibility = editorHomeY(i) >= hTop && editorHomeY(i) + 72 <= hTop + ED_VIEW ? 'visible' : 'hidden';});

swap('editor origin marker',
    q{(264 + editorHomeY(t.lifted.from) + 16) + 'px,0)';},
    q{(264 + editorHomeY(t.lifted.from) - hTop + 16) + 'px,0)';});

# HOME must return to the home stage from anywhere, silently. Upstream only
# has BACK, which at the top level asks "Leave Home?". goScene() already does
# the reset; expose it so device.js can call it for the HOME key.
swap('expose goScene',
    'function fit() {',
    'window.__cleanframeScene = goScene; function fit() {');

# OEM-style dock tiles (styled by assets/platform/oem-tiles.css). When an app
# has native artwork from IconPathHandler, draw it as a full-card banner and
# drop the per-tile label; brand apps included, so Netflix shows its own banner
# rather than upstream's monochrome mark. Text-only mode is left alone.
swap('oem tile art',
    q{body = S.c.apps === 'text' ? '' : appMark(a,},
    q{var oem = S.c.apps !== 'text' && !!a.icon;}
    . q{ body = S.c.apps === 'text' ? '' : oem ? '<span class="mark monogram native-icon oem-art"><span></span><img alt="" data-native-icon="true" src="' + esc(a.icon) + '"></span>' : appMark(a,});

swap('oem tile label',
    q{return body + (S.c.apps === 'icons' ? '' : '<span class="label" style="font-size:' + dockLabelSize(a.id)},
    q{return body + (S.c.apps === 'icons' || oem ? '' : '<span class="label" style="font-size:' + dockLabelSize(a.id)});

# Brand apps (Netflix, YouTube, ...) only learn their package, and so their
# banner, when the installed-app catalog loads, which upstream does lazily on
# opening All apps. Load it at startup so the dock shows real art right away.
swap('oem catalog at start',
    q{norm(); render(); fit(); focusStage(); updateClock(); syncRotation();},
    q{norm(); render(); fit(); focusStage(); updateClock(); syncRotation(); refreshCatalog();});

# With labels gone, name the focused app under the dock the way upstream's
# icons-only mode already does.
swap('oem focus name',
    q{if (S.c.apps !== 'icons' || hs.mode !== 'browse'},
    q{if (S.c.apps === 'text' || hs.mode !== 'browse'});

# Living photos (assets/platform/living.js, LivingPhotos.kt). living.js adds
# the downloaded set to window.CleanFrameWallpapers before main.js runs, so
# the picker, materials and ink need no changes. These edits add the opt-in
# switch to Settings > Background, keep rotation within the family you picked
# (Living photos rotate among themselves, bundled ones among themselves), and
# let living.js redraw Settings when a fetch starts or ends.
swap('living next wall',
    q~function wallIndex(id) {~,
    q~var livingLast = {}; function nextWall(id) { var cur = wall(id), pool = WALLS.filter(function (w) { return !!w.living === !!(cur && cur.living); }), i = 0, k, n;~
    . q~ for (k = 0; k < pool.length; k++) if (pool[k].id === id) i = k;~
    . q~ if (!pool.length) return WALLS[0].id;~
    # Living wallpapers alternate aerial and still, each kind stepping through
    # its own list from where it was last shown.
    . q~ if (cur && cur.living) { livingLast[!!cur.video] = id; n = pool.filter(function (w) { return !!w.video !== !!cur.video; });~
    . q~ if (n.length) { i = -1; for (k = 0; k < n.length; k++) if (n[k].id === livingLast[!cur.video]) i = k; return n[(i + 1) % n.length].id; } }~
    . q~ return pool[(i + 1) % pool.length].id; }~
    . q~ function wallIndex(id) {~);

# A 30-second interval, made for Living photos (aerial 30 s, photo 30 s).
swap('living 30s rotation',
    q~{ id: '5', name: 'Every 5 minutes', min: 5 },~,
    q~{ id: '30s', name: 'Every 30 seconds', min: .5 }, { id: '5', name: 'Every 5 minutes', min: 5 },~);

# Let living.js choose that interval when the feature is first switched on.
swap('living rotation hook',
    q~function applyRotation(value) {~,
    q~window.__cleanframeRotation = function (value) { applyRotation(value); after(); }; function applyRotation(value) {~);

swap('living rotation on open',
    q~initial.wall = WALLS[(wallIndex(initial.wall) + 1) % WALLS.length].id;~,
    q~initial.wall = nextWall(initial.wall);~);

swap('living rotation timed',
    q~setLook({ wall: WALLS[(wallIndex(S.c.wall) + 1) % WALLS.length].id }, { row: 'bg' });~,
    q~setLook({ wall: nextWall(S.c.wall) }, { row: 'bg' });~);

swap('living settings row',
    q~reason: flat ? 'Choose Photo to use wallpaper and rotation.' : '' }
    ];~,
    q~reason: flat ? 'Choose Photo to use wallpaper and rotation.' : '' }~
    . q~
    ].concat(window.CleanFrameLiving && window.CleanFrameLiving.available() ? [{ id: 'living', title: 'Living photos',~
    . q~ items: [{ action: 'background.living', label: window.CleanFrameLiving.label(), description: window.CleanFrameLiving.describe() }] }] : []);~);

swap('living settings ok',
    q~else if (item.action === 'background.rotation') openAppearance('rotation');~,
    q~else if (item.action === 'background.rotation') openAppearance('rotation');~
    . q~ else if (item.action === 'background.living') window.CleanFrameLiving.toggle();~);

swap('living settings hint',
    q~selected.action === 'background.rotation' ? 'Choose a rotation interval' : 'Open on the TV';~,
    q~selected.action === 'background.rotation' ? 'Choose a rotation interval' : selected.action === 'background.living' ? window.CleanFrameLiving.hint() : 'Open on the TV';~);

# Tell living.js which wallpaper is now on screen, so it can start or stop an
# aerial video behind the page and update the place/credit caption.
swap('living shown hook',
    q~S.wallShown = look.wall; S.wallPending = null; S.wallError = null;~,
    q~S.wallShown = look.wall; S.wallPending = null; S.wallError = null;~
    . q~ if (window.__cleanframeShown) window.__cleanframeShown(look, !!previewOnly);~);

# The Living photos row reaches the bottom of the Background panel, where the
# remote hint is drawn; hide the hint on that page so it never overlaps.
swap('living hint space',
    q~hint = selected.disabled ? '' :~,
    q~hint = selected.disabled || t.group === 'background' && window.CleanFrameLiving && window.CleanFrameLiving.available() ? '' :~);

swap('living redraw hook',
    q~function after() {~,
    q~window.__cleanframeAfter = function () { after(); }; function after() {~);

# Upstream's labels name the Samsung home screen. Here that control opens the
# Google TV home screen, so say so. Display strings only; ids are lowercase
# 'samsung' and are left alone.
sub relabel {
    my ($old, $new) = @_;
    my $count = () = $src =~ /\Q$old\E/g;
    die "patch-main: label '$old' not found. Upstream changed; review before patching.\n"
        unless $count >= 1;
    $src =~ s/\Q$old\E/$new/g;
}
relabel(q{Samsung Home}, q{Google TV Home});
relabel("Samsung\xe2\x80\x99s Home screen", "the Google TV Home screen");
relabel(q{'Samsung'}, q{'Google TV'});

open(my $out, '>:raw', $path) or die "cannot write $path: $!\n";
print $out $src;
close($out);
print "patch-main: Home cap $HOME_CAP, editor scrolls, HOME hook exposed, OEM tiles, Living photos, labels say Google TV\n";
