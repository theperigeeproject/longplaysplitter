package pl.perigee.longplaysplitter.resource;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import pl.perigee.longplaysplitter.config.AppIdentity;

/**
 * Server-rendered pages. Every page goes through {@link #baseContext()} — the single
 * place where the application name, version and the caller's role enter the templates.
 */
@Path("")
public class PageResource {

    @Inject
    TemplateEngine templateEngine;

    @Inject
    AppIdentity appIdentity;

    // fully qualified: jakarta.ws.rs.core.Context clashes with org.thymeleaf.context.Context
    @jakarta.ws.rs.core.Context
    SecurityContext securityContext;

    @GET
    @Path("/login.html")
    @Produces(MediaType.TEXT_HTML)
    public Response loginPage(@QueryParam("error") String error) {
        Context ctx = baseContext();
        if (error != null && !error.isBlank()) {
            ctx.setVariable("error", error);
        }
        return Response.ok(templateEngine.process("login", ctx)).build();
    }

    @GET
    @Path("/login-failed.html")
    @Produces(MediaType.TEXT_HTML)
    public Response loginFailedPage(@QueryParam("reason") String reason) {
        Context ctx = baseContext();
        String message = "Your session expired or credentials are invalid.";
        if ("deleted".equals(reason)) {
            message = "Your account has been deleted.";
        } else if ("expired".equals(reason)) {
            message = "Your session has expired.";
        }
        ctx.setVariable("message", message);
        return Response.ok(templateEngine.process("login-failed", ctx)).build();
    }

    /** The landing page: the list of plans (FR-0011 discovery). */
    @GET
    @Path("/")
    @Produces(MediaType.TEXT_HTML)
    public Response plans() {
        return Response.ok(templateEngine.process("dashboard", baseContext())).build();
    }

    /** The editor: one plan — waveform, playback, boundaries, labels (ADR-0023). */
    @GET
    @Path("/ui/plan")
    @Produces(MediaType.TEXT_HTML)
    public Response editor(@QueryParam("id") String id) {
        Context ctx = baseContext();
        ctx.setVariable("planId", id == null ? "" : id);
        return Response.ok(templateEngine.process("editor", ctx)).build();
    }

    @GET
    @Path("/ui/account")
    @Produces(MediaType.TEXT_HTML)
    public Response account() {
        return Response.ok(templateEngine.process("account", baseContext())).build();
    }

    @POST
    @Path("/logout")
    @Produces(MediaType.TEXT_HTML)
    public Response logout() {
        return Response.status(Response.Status.FOUND)
                .header("Location", "/login.html?error=Logged+out")
                .header("Set-Cookie", "longplaysplitter_session=; Max-Age=0; Path=/; HttpOnly; SameSite=Lax")
                .build();
    }

    private Context baseContext() {
        Context ctx = new Context();
        ctx.setVariable("appName", appIdentity.getPrettyName());
        ctx.setVariable("appVersion", appIdentity.getVersion());
        ctx.setVariable("isAdmin", isAdmin());
        return ctx;
    }

    private boolean isAdmin() {
        return securityContext != null && securityContext.isUserInRole("admin");
    }
}
