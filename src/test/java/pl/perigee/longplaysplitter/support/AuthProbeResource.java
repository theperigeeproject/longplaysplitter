package pl.perigee.longplaysplitter.support;

import pl.perigee.longplaysplitter.security.ApiKey;
import pl.perigee.longplaysplitter.security.CurrentApiKey;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.eclipse.microprofile.openapi.annotations.Operation;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Test-only probe endpoint. Reports exactly what {@code BearerAuthFilter} published for
 * the current request, so the filter's side effects can be asserted over HTTP.
 *
 * <p>Lives under {@code /api/} so it is subject to the same HTTP permission rule as the
 * real API, and is hidden from the curated OpenAPI document (ADR 15).</p>
 */
@Path("/api/probe")
@Produces(MediaType.APPLICATION_JSON)
public class AuthProbeResource {

    @Inject
    CurrentApiKey currentApiKey;

    @Inject
    AuthProbeState state;

    @Context
    SecurityContext securityContext;

    @GET
    @Operation(hidden = true)
    public Response probe() {
        ApiKey key = currentApiKey.get();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("currentApiKeyUsername", key == null ? null : key.username);
        body.put("requestPropertyUsername", state.getRequestPropertyUsername());
        body.put("principal", securityContext == null || securityContext.getUserPrincipal() == null
                ? null
                : securityContext.getUserPrincipal().getName());
        body.put("isAdmin", securityContext != null && securityContext.isUserInRole("admin"));
        body.put("authenticationScheme", securityContext == null
                ? null
                : securityContext.getAuthenticationScheme());
        return Response.ok(body).build();
    }
}
