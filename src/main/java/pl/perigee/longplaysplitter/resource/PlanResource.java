package pl.perigee.longplaysplitter.resource;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import pl.perigee.longplaysplitter.album.Renderer;
import pl.perigee.longplaysplitter.audio.BoundedInputStream;
import pl.perigee.longplaysplitter.audio.Peaks;
import pl.perigee.longplaysplitter.audio.RangeSupport;
import pl.perigee.longplaysplitter.dto.ErrorResponse;
import pl.perigee.longplaysplitter.plan.BoundaryRules;
import pl.perigee.longplaysplitter.plan.Naming;
import pl.perigee.longplaysplitter.plan.Plan;
import pl.perigee.longplaysplitter.plan.PlanStore;
import pl.perigee.longplaysplitter.service.PlanService;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The plan API (TDD-0004): CRUD, boundaries, labels, render, audio, peaks, download.
 *
 * <p>Every mutating call answers with the fresh plan document — the editor never needs
 * a second GET (ADR-0023).
 *
 * <p>{@code java.nio.file.Path} is written fully qualified below: {@code jakarta.ws.rs.Path}
 * is the annotation and its name is already taken by the import.
 */
@Path("/api/plans")
@Produces(MediaType.APPLICATION_JSON)
public class PlanResource {

    @Inject
    PlanService service;

    @Inject
    PlanStore store;

    @ConfigProperty(name = "longplaysplitter.source.max-bytes", defaultValue = "536870912")
    long maxBytes;

    // ── create / list / get / delete ───────────────────────────────────

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public Response createFromPath(Map<String, Object> body) {
        String path = body == null ? null : (String) body.get("path");
        try {
            Plan p = service.createFromPath(path);
            return Response.status(Response.Status.CREATED).entity(document(p)).build();
        } catch (PlanService.SourceException e) {
            return fail(e);
        }
    }

    @POST
    @Path("/upload")
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    public Response upload(@QueryParam("bytes") long declaredBytes, InputStream body) {
        try {
            Plan p = service.createFromUpload(body, declaredBytes, maxBytes);
            return Response.status(Response.Status.CREATED).entity(document(p)).build();
        } catch (PlanService.SourceException e) {
            return fail(e);
        } catch (IOException e) {
            return ErrorResponse.of(Response.Status.BAD_REQUEST, "UPLOAD_FAILED", String.valueOf(e.getMessage()));
        }
    }

    @GET
    public Response list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Plan p : store.list()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.id);
            m.put("source", p.source == null ? null : p.source.path);
            m.put("kind", p.source == null ? null : p.source.kind);
            m.put("durationSec", p.source == null ? 0 : p.source.durationSec);
            m.put("boundaries", p.boundaries.size());
            m.put("tracks", p.tracks().size());
            m.put("album", p.defaults.get("album"));
            m.put("lastRun", p.lastRun == null ? null : p.lastRun.at);
            out.add(m);
        }
        return Response.ok(out).build();
    }

    @GET
    @Path("/{id}")
    public Response get(@PathParam("id") String id) {
        try {
            return Response.ok(document(service.get(id))).build();
        } catch (PlanService.SourceException e) {
            return fail(e);
        }
    }

    @DELETE
    @Path("/{id}")
    public Response delete(@PathParam("id") String id) {
        if (!service.delete(id)) {
            return ErrorResponse.of(Response.Status.NOT_FOUND, "PLAN_NOT_FOUND", "no plan with id '" + id + "'");
        }
        return Response.noContent().build();
    }

    // ── boundaries ─────────────────────────────────────────────────────

    @POST
    @Path("/{id}/boundaries")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response addBoundary(@PathParam("id") String id, Map<String, Object> body) {
        Double t = num(body == null ? null : body.get("timeSec"));
        if (t == null) return ErrorResponse.of(Response.Status.BAD_REQUEST, "INVALID_TIME", "timeSec is required");
        try {
            return Response.ok(document(service.addBoundary(id, t))).build();
        } catch (PlanService.SourceException e) {
            return fail(e);
        } catch (IOException e) {
            return io(e);
        }
    }

    @PUT
    @Path("/{id}/boundaries/{bid}")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response moveBoundary(@PathParam("id") String id, @PathParam("bid") String bid, Map<String, Object> body) {
        Double t = num(body == null ? null : body.get("timeSec"));
        if (t == null) return ErrorResponse.of(Response.Status.BAD_REQUEST, "INVALID_TIME", "timeSec is required");
        try {
            return Response.ok(document(service.moveBoundary(id, bid, t))).build();
        } catch (PlanService.SourceException e) {
            return fail(e);
        } catch (IOException e) {
            return io(e);
        }
    }

    @DELETE
    @Path("/{id}/boundaries/{bid}")
    public Response deleteBoundary(@PathParam("id") String id, @PathParam("bid") String bid) {
        try {
            return Response.ok(document(service.deleteBoundary(id, bid))).build();
        } catch (PlanService.SourceException e) {
            return fail(e);
        } catch (IOException e) {
            return io(e);
        }
    }

    // ── labels ─────────────────────────────────────────────────────────

    @PUT
    @Path("/{id}/defaults")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response replaceDefaults(@PathParam("id") String id, Map<String, Object> body) {
        try {
            return Response.ok(document(service.replaceDefaults(id, strings(body)))).build();
        } catch (PlanService.SourceException e) {
            return fail(e);
        } catch (IOException e) {
            return io(e);
        }
    }

    @PUT
    @Path("/{id}/overrides/{key}")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response replaceOverrides(@PathParam("id") String id, @PathParam("key") String key, Map<String, Object> body) {
        try {
            return Response.ok(document(service.replaceOverrides(id, key, strings(body)))).build();
        } catch (PlanService.SourceException e) {
            return fail(e);
        } catch (IOException e) {
            return io(e);
        }
    }

    // ── render ─────────────────────────────────────────────────────────

    @POST
    @Path("/{id}/render")
    public Response render(@PathParam("id") String id) {
        try {
            Plan p = service.get(id);
            java.nio.file.Path source = service.sourcePath(p);
            java.nio.file.Path out = store.outputDir(id);
            Renderer.Result r = Renderer.render(p, source, out);

            // through the store lock: the render took time, the document may have moved on
            store.update(id, fresh -> {
                fresh.lastRun = new Plan.LastRun();
                fresh.lastRun.at = Instant.now().toString();
                fresh.lastRun.tracks = r.tracks().size();
                fresh.lastRun.ok = r.ok();
                fresh.lastRun.errors = r.errors();
            });

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("ok", r.ok());
            body.put("errors", r.errors());
            body.put("tracks", r.tracks().stream().map(t -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("number", t.number());
                m.put("key", t.key());
                m.put("fileName", t.fileName());
                m.put("ok", t.ok());
                m.put("error", t.error());
                return m;
            }).toList());
            body.put("downloadUrl", "/api/plans/" + id + "/download");
            return Response.ok(body).build();
        } catch (PlanService.SourceException e) {
            return fail(e);
        } catch (Exception e) {
            return ErrorResponse.of(Response.Status.CONFLICT, "RENDER_FAILED", String.valueOf(e.getMessage()));
        }
    }

    // ── audio / peaks / download ───────────────────────────────────────

    @GET
    @Path("/{id}/audio")
    @Produces("audio/mpeg")
    public Response audio(@PathParam("id") String id, @Context HttpHeaders headers) {
        try {
            Plan p = service.get(id);
            java.nio.file.Path src = service.sourcePath(p);
            if (src == null || !Files.isRegularFile(src)) {
                return ErrorResponse.of(Response.Status.CONFLICT, "SOURCE_MISSING", "the source file is missing");
            }
            long len = Files.size(src);
            var span = RangeSupport.parse(headers.getHeaderString("Range"), len);

            if (span == null) {
                return Response.ok(Files.newInputStream(src))
                        .header("Accept-Ranges", "bytes")
                        .header(HttpHeaders.CONTENT_LENGTH, len)
                        .build();
            }
            // partial: 206 + Content-Range so the <audio> element can seek (FR-0006)
            InputStream slice = Files.newInputStream(src);
            slice.skipNBytes(span.from());
            return Response.status(Response.Status.PARTIAL_CONTENT)
                    .entity(new BoundedInputStream(slice, span.length()))
                    .header("Accept-Ranges", "bytes")
                    .header(HttpHeaders.CONTENT_LENGTH, span.length())
                    .header("Content-Range", "bytes " + span.from() + "-" + span.to() + "/" + len)
                    .build();
        } catch (PlanService.SourceException e) {
            return fail(e);
        } catch (IOException e) {
            return io(e);
        }
    }

    @GET
    @Path("/{id}/peaks")
    @Produces(MediaType.APPLICATION_OCTET_STREAM)
    public Response peaks(@PathParam("id") String id) {
        try {
            service.get(id);
        } catch (PlanService.SourceException e) {
            return fail(e);
        }
        byte[] peaks = Peaks.read(store.peaksFile(id));
        if (peaks == null) {
            return ErrorResponse.of(Response.Status.NOT_FOUND, "PEAKS_NOT_READY", "peaks have not been computed yet");
        }
        return Response.ok(peaks).build();
    }

    @GET
    @Path("/{id}/download")
    @Produces("application/zip")
    public Response download(@PathParam("id") String id) {
        Plan p;
        try {
            p = service.get(id);
        } catch (PlanService.SourceException e) {
            return fail(e);
        }
        java.nio.file.Path out = store.outputDir(id);
        if (!Files.isDirectory(out)) {
            return ErrorResponse.of(Response.Status.NOT_FOUND, "NO_OUTPUT", "this plan has not been rendered yet");
        }
        List<java.nio.file.Path> files;
        try (var s = Files.list(out)) {
            files = s.filter(Files::isRegularFile).sorted().toList();
        } catch (IOException e) {
            return io(e);
        }
        if (files.isEmpty()) {
            return ErrorResponse.of(Response.Status.NOT_FOUND, "NO_OUTPUT", "the output folder is empty");
        }

        String zipName = Naming.zipName(p.defaults.get("album"));
        StreamingOutput stream = os -> {
            ZipOutputStream zip = new ZipOutputStream(os);
            for (java.nio.file.Path f : files) {
                zip.putNextEntry(new ZipEntry(f.getFileName().toString()));
                Files.copy(f, zip);
                zip.closeEntry();
            }
            zip.finish();
        };
        return Response.ok(stream)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + zipName + "\"")
                .build();
    }

    // ── the document ──────────────────────────────────────────────────

    /** The plan document plus its derived track list (TDD-0004). */
    private Map<String, Object> document(Plan p) {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("version", p.version);
        doc.put("id", p.id);
        doc.put("source", p.source);
        doc.put("peaks", p.peaks);
        doc.put("boundaries", p.boundaries);
        doc.put("defaults", p.defaults);
        doc.put("overrides", p.overrides);

        List<Map<String, Object>> tracks = new ArrayList<>();
        for (BoundaryRules.Track t : p.tracks()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", t.key());
            m.put("number", t.number());
            m.put("fromSec", t.fromSec());
            m.put("toSec", t.toSec());
            m.put("durationSec", t.durationSec());
            m.put("labels", p.labelsFor(t.key()));
            tracks.add(m);
        }
        doc.put("tracks", tracks);
        doc.put("lastRun", p.lastRun);
        return doc;
    }

    // ── helpers ───────────────────────────────────────────────────────

    private static Double num(Object o) {
        if (o instanceof Number n) return n.doubleValue();
        if (o instanceof String s) {
            try { return Double.parseDouble(s); } catch (NumberFormatException e) { return null; }
        }
        return null;
    }

    private static Map<String, String> strings(Map<String, Object> body) {
        Map<String, String> out = new LinkedHashMap<>();
        if (body != null) {
            body.forEach((k, v) -> out.put(k, v == null ? "" : String.valueOf(v)));
        }
        return out;
    }

    private Response fail(PlanService.SourceException e) {
        Response.Status st = switch (e.code) {
            case "PLAN_NOT_FOUND", "BOUNDARY_NOT_FOUND", "SOURCE_NOT_FOUND" -> Response.Status.NOT_FOUND;
            case "SOURCE_MISSING", "SOURCE_TOO_LARGE" -> Response.Status.CONFLICT;
            default -> Response.Status.BAD_REQUEST;
        };
        return ErrorResponse.of(st, e.code, e.getMessage());
    }

    private Response io(IOException e) {
        return ErrorResponse.of(Response.Status.INTERNAL_SERVER_ERROR, "IO_ERROR", String.valueOf(e.getMessage()));
    }
}
