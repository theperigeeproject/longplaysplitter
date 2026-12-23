package pl.perigee.longplaysplitter.security;

import pl.perigee.longplaysplitter.domain.User;
import pl.perigee.longplaysplitter.service.ApiKeyService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Optional;

/**
 * Resolves a Bearer token to an {@link ApiKey} principal.
 *
 * <p>Two sources, in order: the static master key (config), then user-created
 * API keys (hashed with a pepper).</p>
 */
@ApplicationScoped
public class ApiKeyResolver {

    private final String accessKey;

    @Inject
    ApiKeyService apiKeyService;

    public ApiKeyResolver(
            @ConfigProperty(name = "longplaysplitter.auth.token") String accessKey
    ) {
        this.accessKey = accessKey;
    }

    public Optional<ApiKey> resolve(String providedKey) {
        if (providedKey == null || providedKey.isBlank()) {
            return Optional.empty();
        }
        // Static config master key.
        if (providedKey.equals(accessKey)) {
            return Optional.of(ApiKey.MASTER);
        }
        // User-created API keys (hashed).
        String keyHash = apiKeyService.hashKey(providedKey);
        pl.perigee.longplaysplitter.domain.ApiKey entity = apiKeyService.findByKeyHash(keyHash);
        if (entity != null) {
            User user = User.findById(entity.userId);
            if (user != null) {
                return Optional.of(new ApiKey(user.id, user.username, user.role));
            }
        }
        return Optional.empty();
    }
}
