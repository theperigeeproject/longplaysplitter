/* Long Play Splitter editor — one page, one plan (ADR-0023).
 *
 * The plan on disk is the ONLY state. This script keeps view state only:
 * the zoom window, the playhead, the selected boundary, and the local preview of a
 * drag. Every gesture that changes the plan is a request that answers with the fresh
 * document — there is no unsaved boundary list and no sync step.
 *
 * Gestures (see editor.html for the same list in the UI):
 *   click            place a boundary (or select one)
 *   drag marker      move a boundary
 *   dblclick marker  delete a boundary
 *   ctrl + click     move the play cursor to that point
 *   shift + click    nothing (shift is the view modifier)
 *   shift + drag     pan the view left/right
 *   wheel            zoom around the mouse
 *   ctrl + wheel     move the play cursor
 *   shift + wheel    pan the view left/right
 */
(function () {
    'use strict';

    var PLAN_ID = window.PLAN_ID;
    var audio = document.getElementById('audio');
    var canvas = document.getElementById('wave');
    var ctx = canvas.getContext('2d');

    // ── view state (not plan state) ────────────────────────────────────
    var plan = null;          // last document received from the server
    var peaks = null;         // Uint8Array, one byte per 25 ms
    var viewStart = 0, viewEnd = 1;   // zoom window, seconds
    var viewInit = false;             // false until the window is set to the whole file
    var playhead = 0;                 // the play cursor, seconds
    var selected = null;              // boundary id
    var dragId = null, dragTime = null;
    var pan = null;                   // shift-drag view pan: { startX, viewStart0, span0, rectW }
    var suppressNextClick = false;    // a pan must not be followed by a boundary click
    var peaksPoll = null;
    var prelistenStop = null;

    var api = '/api/plans/' + encodeURIComponent(PLAN_ID);
    var WINDOW_MS = 25;
    var MIN_SPAN = 0.5;        // never zoom closer than 0.5 s of audio
    var MAX_ZOOM = 1000;       // matches the zoom slider's range

    function fmt(t) {
        if (!isFinite(t)) return '0:00';
        t = Math.max(0, t);
        var m = Math.floor(t / 60), s = Math.floor(t % 60);
        return m + ':' + String(s).padStart(2, '0');
    }

    /** Time for the readout: gets decimals once the window is under 20 s wide. */
    function fmtFine(t, span) {
        if (span >= 20) return fmt(t);
        if (!isFinite(t)) return '0:00.000';
        t = Math.max(0, t);
        var m = Math.floor(t / 60), s = t - m * 60;
        return m + ':' + s.toFixed(3).padStart(6, '0');
    }

    function esc(s) {
        return s ? String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;') : '';
    }

    function setStatus(id, text) {
        var el = document.getElementById(id);
        if (el) el.textContent = text || '';
    }

    function duration() { return (plan && plan.source) ? plan.source.durationSec : 0; }

    // ── view helpers (no requests here) ────────────────────────────────

    /** Set the visible window, clamped to the file. Keeps the zoom slider in sync. */
    function setView(start, span) {
        var dur = duration();
        if (dur <= 0) return;
        span = Math.max(MIN_SPAN, Math.min(dur, span));
        if (start < 0) start = 0;
        if (start + span > dur) start = Math.max(0, dur - span);
        viewStart = start;
        viewEnd = start + span;
        syncZoomUi();
        updateReadouts();          // zoom and pan must refresh the readout too
    }

    function syncZoomUi() {
        var dur = duration();
        if (dur <= 0) return;
        var z = Math.round(dur / Math.max(0.001, viewEnd - viewStart));
        z = Math.max(1, Math.min(MAX_ZOOM, z));
        var el = document.getElementById('zoom');
        if (el) el.value = String(z);
        var lbl = document.getElementById('zoom-label');
        if (lbl) lbl.textContent = z + '×';
    }

    /** Zoom by factor (>1 in, <1 out), keeping anchorT where it is on screen. */
    function zoomAt(anchorT, factor) {
        var span = viewEnd - viewStart;
        var rel = (anchorT - viewStart) / span;
        rel = Math.max(0, Math.min(1, rel));
        var newSpan = span / factor;
        setView(anchorT - rel * newSpan, newSpan);
        draw();
    }

    /** Move the play cursor — and the audio element's position. */
    function seekTo(t) {
        var dur = duration();
        t = Math.max(0, Math.min(dur, t));
        playhead = t;
        if (audio.readyState >= 1) {
            try { audio.currentTime = t; } catch (e) { /* not seekable yet */ }
        }
        updateReadouts();
        draw();
    }

    // ── load / apply a document ───────────────────────────────────────

    async function load() {
        var res = await fetch(api);
        if (!res.ok) {
            document.getElementById('plan-sub').textContent = 'plan not found';
            return;
        }
        apply(await res.json());
        loadPeaks();
    }

    function apply(doc) {
        plan = doc;
        if (!doc.boundaries) doc.boundaries = [];
        var dur = doc.source ? doc.source.durationSec : 0;

        document.getElementById('plan-title').textContent = (doc.defaults && doc.defaults.album) || 'Plan';
        document.getElementById('plan-sub').textContent =
            (doc.source ? doc.source.path : '') + ' · ' + fmt(dur) + ' · ' + (doc.tracks ? doc.tracks.length : 1) + ' tracks';

        // first document: the window is the whole file. Later: keep the user's zoom,
        // only widen if the file got shorter than the window.
        if (!viewInit) { viewStart = 0; viewEnd = dur || 1; viewInit = true; syncZoomUi(); }
        else if (viewEnd > dur) { viewEnd = dur || 1; if (viewStart >= viewEnd) viewStart = 0; }
        if (selected && !doc.boundaries.some(function (b) { return b.id === selected; })) selected = null;

        fillDefaults();
        renderTracks();
        updateReadouts();
        draw();
    }

    async function loadPeaks() {
        if (plan && plan.peaks && plan.peaks.state === 'done') {
            var res = await fetch(api + '/peaks');
            if (res.ok) {
                peaks = new Uint8Array(await res.arrayBuffer());
                setStatus('peaks-status', '');
                draw();
                return;
            }
        }
        setStatus('peaks-status', 'computing waveform…');
        if (!peaksPoll) peaksPoll = setInterval(async function () {
            var r = await fetch(api);
            if (!r.ok) return;
            var d = await r.json();
            if (d.peaks && d.peaks.state === 'done') {
                clearInterval(peaksPoll); peaksPoll = null;
                apply(d);
                loadPeaks();
            } else if (d.peaks && d.peaks.state === 'error') {
                clearInterval(peaksPoll); peaksPoll = null;
                setStatus('peaks-status', 'waveform failed');
            }
        }, 1000);
    }

    // ── drawing ────────────────────────────────────────────────────────

    function timeToX(t) {
        return ((t - viewStart) / (viewEnd - viewStart)) * canvas.width;
    }

    function xToTime(x) {
        return viewStart + (x / canvas.width) * (viewEnd - viewStart);
    }

    function draw() {
        if (!plan) return;
        var w = canvas.width, h = canvas.height;
        var style = getComputedStyle(document.body);

        ctx.clearRect(0, 0, w, h);
        ctx.fillStyle = style.getPropertyValue('--input-bg') || '#111';
        ctx.fillRect(0, 0, w, h);

        // waveform: one bar per pixel column, max of the peaks in that bucket
        if (peaks && peaks.length > 0) {
            var span = viewEnd - viewStart;
            if (span <= 0) span = 1;
            ctx.fillStyle = style.getPropertyValue('--title') || '#69c';
            for (var x = 0; x < w; x++) {
                var i0 = Math.floor((viewStart + (x / w) * span) * 1000 / WINDOW_MS);
                var i1 = Math.max(i0 + 1, Math.floor((viewStart + ((x + 1) / w) * span) * 1000 / WINDOW_MS));
                var max = 0;
                for (var i = i0; i < i1 && i < peaks.length; i++) {
                    if (i >= 0 && peaks[i] > max) max = peaks[i];
                }
                var amp = Math.min(1, (max / 255) * 2.2);   // display gain only (FR-0004)
                var bh = Math.max(1, amp * (h / 2 - 8));
                ctx.fillRect(x, h / 2 - bh, 1, bh * 2);
            }
        }

        // the playhead
        var px = timeToX(playhead);
        if (px >= 0 && px <= w) {
            ctx.strokeStyle = style.getPropertyValue('--btn-green') || '#4c8';
            ctx.lineWidth = 1;
            ctx.beginPath(); ctx.moveTo(px, 0); ctx.lineTo(px, h); ctx.stroke();
        }

        // boundaries (a dragged one is previewed at its dragged time)
        (plan.boundaries || []).forEach(function (b) {
            var t = (b.id === dragId && dragTime !== null) ? dragTime : b.timeSec;
            var bx = timeToX(t);
            if (bx < 0 || bx > w) return;
            var sel = (b.id === selected);
            ctx.strokeStyle = sel ? (style.getPropertyValue('--btn-gold') || '#fc4')
                                  : (style.getPropertyValue('--btn-red') || '#f66');
            ctx.lineWidth = sel ? 3 : 2;
            ctx.beginPath(); ctx.moveTo(bx, 0); ctx.lineTo(bx, h); ctx.stroke();
            ctx.fillStyle = ctx.strokeStyle;
            ctx.fillRect(bx - 3, 0, 6, 10);
        });
    }

    function updateReadouts() {
        var span = viewEnd - viewStart;
        document.getElementById('time-readout').textContent =
            fmtFine(playhead, span) + ' · view ' + fmtFine(viewStart, span) + '–' + fmtFine(viewEnd, span);
        var sel = plan && selected ? (plan.boundaries || []).find(function (b) { return b.id === selected; }) : null;
        document.getElementById('sel-readout').textContent = sel ? ('boundary ' + sel.id + ' @ ' + sel.timeSec.toFixed(3) + ' s') : '';
    }

    // ── gesture → request (ADR-0023) ────────────────────────────────────

    /**
     * All plan writes are serialized: an edit made while another request is still on the
     * wire must not be answered by a document that predates it. One promise chain, in
     * order — the response of request N is applied before request N+1 is sent.
     */
    var pendingWrite = Promise.resolve();
    function enqueueWrite(fn) {
        pendingWrite = pendingWrite.then(fn, fn);
        return pendingWrite;
    }

    async function apiCall(method, path, body) {
        var opts = { method: method, headers: {} };
        if (body !== undefined) {
            opts.headers['Content-Type'] = 'application/json';
            opts.body = JSON.stringify(body);
        }
        var res = await fetch(api + path, opts);
        var data = null;
        try { data = await res.json(); } catch (e) { /* no body */ }
        if (!res.ok) {
            alert((data && (data.message || data.error)) || ('request failed: ' + res.status));
            return null;
        }
        return data;
    }

    async function addBoundaryAt(t) {
        return enqueueWrite(async function () {
            var doc = await apiCall('POST', '/boundaries', { timeSec: t });
            if (doc) apply(doc);
        });
    }

    async function moveBoundaryTo(id, t) {
        return enqueueWrite(async function () {
            var doc = await apiCall('PUT', '/boundaries/' + encodeURIComponent(id), { timeSec: t });
            if (doc) apply(doc);
        });
    }

    async function removeBoundary(id) {
        return enqueueWrite(async function () {
            var doc = await apiCall('DELETE', '/boundaries/' + encodeURIComponent(id));
            if (doc) { selected = null; apply(doc); }
        });
    }

    // ── canvas interaction ──────────────────────────────────────────────

    function eventTime(ev) {
        var r = canvas.getBoundingClientRect();
        var x = (ev.clientX - r.left) * (canvas.width / r.width);
        return xToTime(x);
    }

    function markerAt(ev) {
        var r = canvas.getBoundingClientRect();
        var x = (ev.clientX - r.left) * (canvas.width / r.width);
        var best = null, bestD = 8;
        (plan.boundaries || []).forEach(function (b) {
            var d = Math.abs(timeToX(b.timeSec) - x);
            if (d < bestD) { bestD = d; best = b; }
        });
        return best;
    }

    canvas.addEventListener('mousedown', function (ev) {
        if (!plan) return;
        if (ev.shiftKey) {
            // shift+drag pans the view — no boundary is touched, no click follows
            var r = canvas.getBoundingClientRect();
            pan = { startX: ev.clientX, viewStart0: viewStart, span0: viewEnd - viewStart, rectW: r.width };
            ev.preventDefault();
            return;
        }
        var m = markerAt(ev);
        if (m) {
            selected = m.id;
            dragId = m.id;
            dragTime = m.timeSec;
            updateReadouts(); draw();
        }
    });

    canvas.addEventListener('mousemove', function (ev) {
        if (pan) {
            var dx = ev.clientX - pan.startX;
            var dt = -dx * (pan.span0 / Math.max(1, pan.rectW));
            setView(pan.viewStart0 + dt, pan.span0);
            draw();
            return;
        }
        if (dragId === null) return;
        dragTime = Math.max(0, Math.min(duration(), eventTime(ev)));
        draw();
    });

    window.addEventListener('mouseup', async function () {
        if (pan) {
            pan = null;
            // the click the browser fires right after this mouseup must not place a
            // boundary — one shot, so the next real click still works
            suppressNextClick = true;
            return;
        }
        if (dragId === null) return;
        var id = dragId, t = dragTime;
        dragId = null; dragTime = null;
        if (t === null) return;
        var b = plan.boundaries.find(function (x) { return x.id === id; });
        if (b && Math.abs(b.timeSec - t) > 0.0005) {
            await moveBoundaryTo(id, t);
        } else { draw(); }
    });

    canvas.addEventListener('click', async function (ev) {
        if (!plan) return;
        if (suppressNextClick) { suppressNextClick = false; return; }   // the click of a pan

        if (ev.ctrlKey || ev.metaKey) {                       // ctrl+click → play cursor
            ev.preventDefault();
            seekTo(eventTime(ev));
            return;
        }
        if (ev.shiftKey) return;                              // shift+click does nothing

        var m = markerAt(ev);
        if (m) { selected = m.id; updateReadouts(); draw(); return; }
        var t = eventTime(ev);
        if (t <= 0 || t >= duration()) return;
        await addBoundaryAt(t);
    });

    canvas.addEventListener('dblclick', async function (ev) {
        if (!plan) return;
        var m = markerAt(ev);
        if (m) { ev.preventDefault(); await removeBoundary(m.id); }
    });

    // ── wheel: zoom / play cursor / pan ─────────────────────────────────

    canvas.addEventListener('wheel', function (ev) {
        if (!plan) return;
        ev.preventDefault();                                  // never scroll the page

        var scale = ev.deltaMode === 1 ? 16 : (ev.deltaMode === 2 ? 400 : 1);
        var dy = ev.deltaY * scale;
        var dx = ev.deltaX * scale;
        var span = viewEnd - viewStart;

        if (ev.ctrlKey || ev.metaKey) {                       // ctrl+wheel → play cursor
            var step = Math.max(0.02, span / 200);
            seekTo(playhead + (dy / 100) * step);
            return;
        }
        if (ev.shiftKey || (dy === 0 && dx !== 0)) {          // shift+wheel → pan the view
            var delta = dy !== 0 ? dy : dx;
            setView(viewStart + (delta / 100) * span * 0.1, span);
            draw();
            return;
        }
        zoomAt(eventTime(ev), Math.pow(1.25, -dy / 100));     // plain wheel → zoom at mouse
    }, { passive: false });

    // ── keyboard ───────────────────────────────────────────────────────

    window.addEventListener('keydown', async function (ev) {
        if (!plan) return;
        var tag = (document.activeElement && document.activeElement.tagName) || '';
        if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return;

        if (ev.key === ' ') { ev.preventDefault(); togglePlay(); return; }
        if (ev.key === 'Home') { ev.preventDefault(); seekTo(0); return; }
        if (ev.key === 'End') { ev.preventDefault(); seekTo(duration()); return; }

        if (ev.key === 'Delete' || ev.key === 'Backspace') {
            if (selected) { ev.preventDefault(); await removeBoundary(selected); }
            return;
        }

        if (ev.key === 'ArrowLeft' || ev.key === 'ArrowRight') {
            var dir = ev.key === 'ArrowLeft' ? -1 : 1;
            ev.preventDefault();
            if (selected) {
                var b = plan.boundaries.find(function (x) { return x.id === selected; });
                if (!b) return;
                await moveBoundaryTo(selected, b.timeSec + dir * (ev.shiftKey ? 0.1 : 0.01));
            } else {
                seekTo(playhead + dir * (ev.shiftKey ? 5 : 0.5));   // no selection → play cursor
            }
        }
    });

    // ── zoom slider ─────────────────────────────────────────────────────

    var zoomEl = document.getElementById('zoom');
    zoomEl.addEventListener('input', function () {
        if (!plan) return;
        var z = parseFloat(zoomEl.value);          // 1 .. MAX_ZOOM
        var dur = duration();
        var span = dur / z;
        var anchor = (playhead >= viewStart && playhead <= viewEnd) ? playhead : (viewStart + viewEnd) / 2;
        setView(anchor - span / 2, span);
        draw();
    });

    // ── playback ───────────────────────────────────────────────────────

    function togglePlay() {
        if (audio.paused) { audio.play(); } else { audio.pause(); }
    }

    document.getElementById('btn-play').addEventListener('click', togglePlay);
    audio.addEventListener('play', function () { document.getElementById('btn-play').textContent = '❚❚ Pause'; });
    audio.addEventListener('pause', function () { document.getElementById('btn-play').textContent = '▶ Play'; });
    audio.addEventListener('timeupdate', function () {
        playhead = audio.currentTime;
        if (prelistenStop !== null && playhead >= prelistenStop) {
            audio.pause(); prelistenStop = null;
        }
        // while playing, follow the cursor so it never walks out of the window
        if (!audio.paused && (playhead < viewStart || playhead > viewEnd)) {
            var span = viewEnd - viewStart;
            setView(playhead - span * 0.1, span);
        }
        updateReadouts();
        draw();
    });

    document.getElementById('btn-prelisten').addEventListener('click', function () {
        if (!plan) return;
        var anchor = playhead;
        var sel = plan.boundaries.find(function (b) { return b.id === selected; });
        if (sel) anchor = sel.timeSec;
        seekTo(Math.max(0, anchor - 5));
        prelistenStop = anchor;
        audio.play();
    });

    // ── labels ──────────────────────────────────────────────────────────

    function fillDefaults() {
        var d = (plan && plan.defaults) || {};
        document.querySelectorAll('#defaults input[data-field]').forEach(function (inp) {
            // never clobber the field the user is typing in — apply() runs after every
            // response, and a timeline click must not wipe unsaved album tags
            if (document.activeElement === inp) return;
            inp.value = d[inp.getAttribute('data-field')] || '';
        });
    }

    // Every album-tag edit is a request (ADR-0023): leaving a field saves the set.
    function wireDefaults() {
        document.querySelectorAll('#defaults input[data-field]').forEach(function (inp) {
            inp.addEventListener('change', function () { saveDefaults(); });
        });
    }

    async function saveDefaults() {
        return enqueueWrite(async function () {
            // read the fields when the request is actually sent — a queued save must not
            // carry the values of the moment the user pressed a key
            var body = {};
            document.querySelectorAll('#defaults input[data-field]').forEach(function (inp) {
                body[inp.getAttribute('data-field')] = inp.value;
            });
            var doc = await apiCall('PUT', '/defaults', body);
            if (doc) { apply(doc); setStatus('defaults-status', 'saved'); }
        });
    }

    /** The override columns of the tracks table (FR-0010). */
    var TRACK_FIELDS = [
        { key: 'title',  cls: 'tr-title',  label: 'Title' },
        { key: 'artist', cls: 'tr-artist', label: 'Artist' }
    ];

    function renderTracks() {
        var box = document.getElementById('tracks');
        if (!plan.tracks || plan.tracks.length === 0) {
            box.innerHTML = '<div class="muted">No tracks yet.</div>';
            return;
        }
        var d = plan.defaults || {};
        var head = '<th>#</th><th>From</th><th>To</th><th>Len</th>';
        TRACK_FIELDS.forEach(function (f) { head += '<th>' + f.label + '</th>'; });
        var html = '<table><thead><tr>' + head + '</tr></thead><tbody>';

        plan.tracks.forEach(function (t) {
            var ov = (plan.overrides && plan.overrides[t.key]) || {};
            html += '<tr data-key="' + esc(t.key) + '">'
                + '<td>' + t.number + '</td>'
                + '<td class="small">' + fmt(t.fromSec) + '</td>'
                + '<td class="small">' + fmt(t.toSec) + '</td>'
                + '<td class="small">' + fmt(t.durationSec) + '</td>';
            TRACK_FIELDS.forEach(function (f) {
                var own = (ov[f.key] || '').trim();
                // an override is marked by its border; an empty field shows the album
                // default as a placeholder — what an override will replace
                html += '<td><input type="text" class="' + f.cls + (own ? ' is-override' : '')
                    + '" value="' + esc(own) + '" placeholder="' + esc(d[f.key] || '') + '"></td>';
            });
            html += '</tr>';
        });
        html += '</tbody></table>';
        box.innerHTML = html;

        box.querySelectorAll('input').forEach(function (inp) {
            // live border: an override is visible the moment you type it, not after the
            // round trip
            inp.addEventListener('input', function () {
                inp.classList.toggle('is-override', inp.value.trim().length > 0);
            });
            inp.addEventListener('change', function () {
                var tr = inp.closest('tr');
                var key = tr.getAttribute('data-key');
                enqueueWrite(async function () {
                    // the WHOLE override set for this track, read at send time: an empty
                    // field means "inherit the album default" (FR-0010)
                    var body = {};
                    TRACK_FIELDS.forEach(function (f) {
                        var v = tr.querySelector('.' + f.cls).value.trim();
                        if (v) body[f.key] = v;
                    });
                    var doc = await apiCall('PUT', '/overrides/' + encodeURIComponent(key), body);
                    if (doc) apply(doc);
                });
            });
        });
    }

    // ── render ──────────────────────────────────────────────────────────

    async function render() {
        setStatus('render-status', 'rendering…');
        document.getElementById('btn-render').disabled = true;
        try {
            var res = await fetch(api + '/render', { method: 'POST' });
            var data = await res.json();
            if (!res.ok) {
                setStatus('render-status', (data && (data.message || data.error)) || 'render failed');
                return;
            }
            setStatus('render-status', data.ok + ' track(s) ok' + (data.errors ? ', ' + data.errors + ' failed' : ''));
            var html = '<table><thead><tr><th>#</th><th>File</th><th>Result</th></tr></thead><tbody>';
            data.tracks.forEach(function (t) {
                html += '<tr><td>' + t.number + '</td><td class="small">' + esc(t.fileName) + '</td>'
                    + '<td class="small">' + (t.ok ? '<span class="pill pill-done">ok</span>'
                                                  : '<span class="pill pill-failed">' + esc(t.error) + '</span>') + '</td></tr>';
            });
            html += '</tbody></table>';
            document.getElementById('render-results').innerHTML = html;

            var dl = document.getElementById('btn-download');
            dl.href = data.downloadUrl;
            dl.style.display = 'inline-block';
        } catch (e) {
            setStatus('render-status', 'render failed');
        } finally {
            document.getElementById('btn-render').disabled = false;
        }
    }

    window.saveDefaults = saveDefaults;
    window.render = render;

    // ── go ──────────────────────────────────────────────────────────────

    if (!PLAN_ID) {
        document.getElementById('plan-sub').textContent = 'no plan id';
    } else {
        audio.src = api + '/audio';
        audio.addEventListener('loadedmetadata', function () { draw(); });
        wireDefaults();          // album-tag edits save on blur (ADR-0023)
        load();
    }
})();
