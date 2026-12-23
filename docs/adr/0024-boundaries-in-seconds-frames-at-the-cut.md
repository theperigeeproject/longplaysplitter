# ADR-0024 — A boundary is a time; the frame is chosen at the cut

## Status

Accepted

## Context

A cut can be positioned in two currencies: seconds (what the user hears and sees on the
ruler) or a frame index (what the slicer needs). Storing the frame index makes the
boundary exact forever, but binds the plan to the source's frame table — and a
boundary would become meaningless if the source were replaced or the table rebuilt.

## Decision

The plan stores boundaries in **seconds** (`double`, millisecond precision). The
conversion to a byte offset happens in one place, at render time, through the frame
table (TDD-0001 §4):

```
offset(t) = offset of the first frame with startSec >= t, clamped to the audio
```

The same function computes the end of track k and the start of track k+1, so the two
always meet at the same byte.

## Consequences

- The user manipulates exactly the quantity they perceive; no "frame 4183" in the UI.
- A boundary is not tied to a source: swapping the source keeps the boundary, and the
  frame is recomputed (it will land slightly differently — the user will see it).
- The mapping is monotonic and idempotent: two equal times cannot produce two
  different offsets, and a boundary can never land outside the audio.
- Rounding is not the cut's problem: the cut is defined by frames, not by the double —
  a boundary a microsecond off still resolves to the same frame.
