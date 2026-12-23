# ADR-0023 — The editor is one page; the plan is the client's state

## Status

Accepted

## Context

The cutting surface is a canvas, a `<audio>` element and a label table that all must
agree about one boundary list. The tempting design is a JS model (an array of
boundaries, labels, a dirty flag) that syncs to the server when convenient.

That model has two sources of truth and a whole class of drift bugs: a marker dragged
and not yet saved, a label typed into a row that no longer exists after a split.

## Decision

The editor is **one server-rendered page** (Thymeleaf + one vanilla JS module, no
build step — Perigee's house rule). The **plan on disk is the only state**:

- every gesture that changes the plan is a request that changes the plan and returns
  the new plan;
- the page's JavaScript keeps no long-lived boundary list — it re-renders the timeline
  and the label table from the answer of the last request;
- playback (the playhead, the zoom window, the selected marker) is *view state* and
  lives in the page, not in the plan.

No cross-page transport, no navigation interception: the editor is one page and a
navigation away from it is a real navigation (nothing must keep playing).

## Consequences

- No unsaved state, no "are you sure?" prompts, no sync conflict possible.
- The gesture → request → re-render loop is simple and identical for every gesture;
  a drag does its preview locally and commits one request on release.
- The page is not a live-updating SPA: two tabs on the same plan would fight, last
  write wins. Accepted for a single-owner tool.
- The waveform (peaks) and the source audio are served as plain GETs; the page fetches
  them and draws/plays — no framework, no bundler.
