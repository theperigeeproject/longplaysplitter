# Long Play Splitter

Turns one long audio file into an album: one mp3 in, one folder of ID3-tagged mp3
tracks out.

## What it does

**In** — one long mp3: a local path on this machine, or upload it from the browser.

**Edit** — a waveform with playback to find the cuts, and a table to label the tracks:

| gesture | does |
|---|---|
| click | place a boundary |
| drag marker | move a boundary |
| double-click marker | delete a boundary |
| arrows on a selected marker | nudge 10 ms (shift = 100 ms) |
| ctrl + click | move the play cursor |
| space | play / pause |
| Home / End | file start / end |
| wheel | zoom at the mouse |
| shift + wheel, shift + drag | pan the view |
| ctrl + wheel | move the play cursor |

Album tags (artist, album, album artist, year, genre, comment) apply to every track; a
per-track title or artist is an override (the field shows the album value greyed as
placeholder, and its border turns gold when it is a real override).

**Out** — Render cuts the source at the boundaries, tags each track (ID3v2.3, track
number as `n/total`) and writes them to the plan's `output/` folder as
`01 - Title.mp3`. Download zips that folder in one go. The audio is copied byte for
byte — never re-encoded.

## Build

```bash
./build.sh      # mvn -B clean package → target/long-play-splitter-0.1.0-runner.jar
```

## app.properties

`src/main/resources/application.properties` ships with `change-me` credentials and the
app refuses to boot until they are set. For a local run put them in
`dev.application.properties` (gitignored, layered on top by `run.sh`) — copy
`dev.application.properties.sample`:

```properties
longplaysplitter.auth.token=dev-master-key
longplaysplitter.api-key.pepper=dev-pepper
longplaysplitter.work.root=./data/longplaysplitter
```

| property | default | what |
|---|---|---|
| `longplaysplitter.auth.token` | `change-me` | master Bearer token — must change |
| `longplaysplitter.api-key.pepper` | `change-me` | pepper for user API keys — must change |
| `longplaysplitter.work.root` | `./data/longplaysplitter` | where plans live (`plans/<id>/plan.json`, `peaks.bin`, `output/`) |
| `longplaysplitter.source.max-bytes` | `536870912` | upload cap |
| `longplaysplitter.auth.admin.username` / `.password` | `admin` / `admin` | admin seeded on first boot |
| `longplaysplitter.pretty.name` | `Long Play Splitter` | brand in the UI |
| `longplaysplitter.theme.*` | stock dark | theme colours → `/css/theme.css` |

## Run

```bash
./run.sh        # java -jar target/*-runner.jar → http://127.0.0.1:8080
```

Log in with `admin` / `admin`. Then: paste a path or upload an mp3 → the waveform
appears (peaks compute in the background) → place boundaries → fill the tags →
**Render** → **Download zip**.
