# ADR-0022 — A track is identified by the marker that starts it

## Status

Accepted

## Context

Tracks are not stored — they are derived from the boundary list (FR-0008). But labels
(FR-0010) must attach to a *track*, and the user will edit labels, then insert a
boundary above that track, then edit labels again.

If a label set were keyed by track **index**, inserting a boundary at position 3 would
silently move every label from 3 onwards to the wrong track. That is a data-loss bug
with no error message.

## Decision

A track's identity is **the boundary id that starts it**; the first track is keyed
`start`. An override set is a map from that key to field values.

`Boundary` carries a stable generated id; the id survives a move and dies with the
boundary. Track number is *never* stored — it is the position in the boundary order,
computed at render time.

## Consequences

- Inserting a boundary splits a track: the upper part keeps the key `start` (or the
  boundary id it had), the lower part starts with the new boundary id and therefore
  has no labels yet — visible as blank, not as someone else's title.
- Deleting a boundary deletes the key of the track that started on it: that label set
  is gone (documented in FR-0007, deliberate — there is no track left that it describes).
- No renumbering pass anywhere; no index arithmetic on labels.
- The render order (1..N) is a pure projection of the boundary list, so the `TRCK`
  frame can never disagree with the file order.
