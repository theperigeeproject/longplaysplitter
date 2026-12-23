# ADR-0020 — The audio path is a byte copy; decoding exists only for the waveform

## Status

Accepted

## Context

Long Play Splitter produces mp3 tracks from an mp3 source. The obvious implementation is
decode → re-encode, which brings a full codec, a quality decision, slow runs and
generational loss. The actual requirement is only: *cut at the right place*.

## Decision

The system has two audio paths that never touch each other:

- **analysis path (read-only)** — decode for loudness: the frame walk (TDD-0001) and
  the peaks decoder (TDD-0002). It reads the source and produces arrays. It writes no
  audio.
- **production path (write)** — a byte copy of a frame range, then a tag block
  (TDD-0001 §5, TDD-0003). It never decodes.

No code in the production path may call the decoder. Cutting is frame arithmetic.

## Consequences

- Output tracks are bit-identical to the source in their audio payload (NFR-0001).
- The run can never be slower than disk and never changes the sound.
- Bit-reservoir bits at a slice's first frame are lost (FR-0013) — accepted in exchange.
- A future feature that changes audio (normalise, fade, transcode) does **not** belong
  in this architecture; it would be a second pipeline with its own ADR.
