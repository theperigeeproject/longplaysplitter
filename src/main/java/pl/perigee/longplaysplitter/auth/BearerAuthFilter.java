package pl.perigee.longplaysplitter.auth;

import pl.perigee.longplaysplitter.dto.ErrorResponse;
import pl.perigee.longplaysplitter.security.ApiKey;
import pl.perigee.longplaysplitter.security.ApiKeyResolver;
import pl.perigee.longplaysplitter.security.CurrentApiKey;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.ext.Provider;

import java.io.IOException;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.Optional;
import java.util.Set;

/**
 * Enforces Bearer-token auth on every endpoint except the form-login plumbing
 * (login page, login-failed page, logout) and endpoints annotated {@link NoBearerAuth}.
 *
 * <p>Already-authenticated sessions (form login) pass straight through; everything
 * else must present a valid <code>Authorization: Bearer &lt;token&gt;</code> header.</p>
 *
 * <p>On success the resolved principal is published both as the request-scoped
 * {@link CurrentApiKey} and as the {@link #REQUEST_PROPERTY_API_KEY} request property,
 * so downstream code can read the key that authenticated the call.</p>
 *
 * <p>Failures use the standard error envelope (ADR 17).</p>
 */
@Provider
@Priority(Priorities.AUTHENTICATION)
public class BearerAuthFilter implements ContainerRequestFilter {

    /** Request property holding the resolved {@link ApiKey}, for downstream code. */
    public static final String REQUEST_PROPERTY_API_KEY = "longplaysplitter.api-key";

    private static final Set<String> PUBLIC_PATHS = Set.of(
            "login.html",
            "login-failed.html",
            "logout"
    );

    @Inject
    ApiKeyResolver apiKeyResolver;

    @Inject
    CurrentApiKey currentApiKey;

    @Context
    ResourceInfo resourceInfo;

    @Override
    public void filter(ContainerRequestContext requestContext) throws IOException {
        if (isNoAuthEndpoint()) {
            return;
        }

        String path = requestContext.getUriInfo().getPath();
        if (path.startsWith("/")) {
            path = path.substring(1);
        }

        if (PUBLIC_PATHS.contains(path)) {
            return;
        }

        // Already authenticated via session (form login) — allow through.
        SecurityContext sec = requestContext.getSecurityContext();
        if (sec != null && sec.getUserPrincipal() != null) {
            return;
        }

        String authHeader = requestContext.getHeaderString(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            requestContext.abortWith(ErrorResponse.of(Response.Status.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authorization: Bearer <token> required."));
            return;
        }

        String providedKey = authHeader.substring(7).trim();
        Optional<ApiKey> resolved = apiKeyResolver.resolve(providedKey);
        if (resolved.isEmpty()) {
            requestContext.abortWith(ErrorResponse.of(Response.Status.UNAUTHORIZED, "UNAUTHORIZED",
                    "Invalid token."));
            return;
        }

        ApiKey apiKey = resolved.get();
        currentApiKey.set(apiKey);
        requestContext.setProperty(REQUEST_PROPERTY_API_KEY, apiKey);
        requestContext.setSecurityContext(new ApiKeySecurityContext(apiKey));
    }

    private boolean isNoAuthEndpoint() {
        Class<?> resourceClass = resourceInfo.getResourceClass();
        Method resourceMethod = resourceInfo.getResourceMethod();

        return resourceClass != null && resourceClass.isAnnotationPresent(NoBearerAuth.class)
                || resourceMethod != null && resourceMethod.isAnnotationPresent(NoBearerAuth.class);
    }

    private static class ApiKeySecurityContext implements SecurityContext {

        private final ApiKey apiKey;

        ApiKeySecurityContext(ApiKey apiKey) {
            this.apiKey = apiKey;
        }

        @Override
        public Principal getUserPrincipal() {
            return () -> apiKey.username;
        }

        @Override
        public boolean isUserInRole(String role) {
            return apiKey.isAdmin() && "admin".equals(role);
        }

        @Override
        public boolean isSecure() {
            return false;
        }

        @Override
        public String getAuthenticationScheme() {
            return "Bearer";
        }
    }
}
