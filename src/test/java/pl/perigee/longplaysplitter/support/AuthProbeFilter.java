package pl.perigee.longplaysplitter.support;

import pl.perigee.longplaysplitter.auth.BearerAuthFilter;
import pl.perigee.longplaysplitter.security.ApiKey;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.ext.Provider;

/**
 * Test-only filter that runs after {@code BearerAuthFilter} (AUTHENTICATION, 1000) and
 * copies the {@code longplay.api-key} request property into {@link AuthProbeState}.
 *
 * <p>Needed because a JAX-RS resource cannot read request properties directly — this is
 * the only way to assert that {@code BearerAuthFilter} publishes the property at all
 * (regression guard for 00001006).</p>
 */
@Provider
@Priority(Priorities.AUTHORIZATION)
public class AuthProbeFilter implements ContainerRequestFilter {

    @Inject
    AuthProbeState state;

    @Override
    public void filter(ContainerRequestContext requestContext) {
        Object property = requestContext.getProperty(BearerAuthFilter.REQUEST_PROPERTY_API_KEY);
        if (property instanceof ApiKey apiKey) {
            state.setRequestPropertyUsername(apiKey.username);
        }
    }
}
