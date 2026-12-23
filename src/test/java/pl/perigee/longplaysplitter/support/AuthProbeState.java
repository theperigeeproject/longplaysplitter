package pl.perigee.longplaysplitter.support;

import jakarta.enterprise.context.RequestScoped;

/**
 * Test-only request-scoped carrier: {@link AuthProbeFilter} copies the
 * {@code longplay.api-key} request property into it so {@link AuthProbeResource}
 * can report what {@code BearerAuthFilter} actually published.
 *
 * <p>The field is private on purpose. Injected beans are CDI client proxies, so a direct
 * field access would write to the proxy instance instead of the request-scoped contextual
 * instance — the value would then leak across requests. All access must go through these
 * methods so the proxy delegates to the real instance.</p>
 */
@RequestScoped
public class AuthProbeState {

    private String requestPropertyUsername;

    public String getRequestPropertyUsername() {
        return requestPropertyUsername;
    }

    public void setRequestPropertyUsername(String requestPropertyUsername) {
        this.requestPropertyUsername = requestPropertyUsername;
    }
}
