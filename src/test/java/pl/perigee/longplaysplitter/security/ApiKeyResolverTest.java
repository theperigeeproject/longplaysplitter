package pl.perigee.longplaysplitter.security;

import pl.perigee.longplaysplitter.domain.User;
import pl.perigee.longplaysplitter.service.ApiKeyService;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ApiKeyResolver} — the two token sources (config master key, hashed user keys)
 * and the failure modes that must resolve to empty.
 *
 * <p>Runs under the {@code test} profile, so the master key is {@code test-master-key}
 * (see the {@code %test.*} block in application.properties).</p>
 */
@QuarkusTest
class ApiKeyResolverTest {

    private static final String MASTER_TOKEN = "test-master-key";

    @Inject
    ApiKeyResolver resolver;

    @Inject
    ApiKeyService apiKeyService;

    private String userId;
    private String username;

    @BeforeEach
    void createOwningUser() {
        userId = UUID.randomUUID().toString();
        username = "resolver-" + userId;
        String id = userId;
        String name = username;
        QuarkusTransaction.requiringNew().run(() -> {
            User user = User.create(name, "not-a-real-hash", "user");
            user.id = id;
            user.persist();
        });
    }

    @AfterEach
    void deleteOwningUser() {
        String id = userId;
        QuarkusTransaction.requiringNew().run(() -> {
            pl.perigee.longplaysplitter.domain.ApiKey.delete("userId", id);
            User.deleteById(id);
        });
    }

    @Test
    void masterKeyResolvesToTheMasterPrincipal() {
        Optional<ApiKey> resolved = resolver.resolve(MASTER_TOKEN);

        assertTrue(resolved.isPresent());
        ApiKey key = resolved.get();
        assertEquals("master", key.username);
        assertEquals("admin", key.role);
        assertNull(key.userId, "the master key belongs to no user row");
        assertTrue(key.isAdmin());
    }

    @Test
    void userKeyResolvesToItsOwningUser() {
        String rawKey = apiKeyService.create(userId, "resolver-test").rawKey;

        Optional<ApiKey> resolved = resolver.resolve(rawKey);

        assertTrue(resolved.isPresent(), "a freshly created key must resolve");
        ApiKey key = resolved.get();
        assertEquals(userId, key.userId);
        assertEquals(username, key.username);
        assertEquals("user", key.role);
        assertFalse(key.isAdmin());
    }

    @Test
    void nullBlankAndUnknownKeysResolveToEmpty() {
        assertTrue(resolver.resolve(null).isEmpty(), "null must not resolve");
        assertTrue(resolver.resolve("").isEmpty(), "empty must not resolve");
        assertTrue(resolver.resolve("   ").isEmpty(), "blank must not resolve");
        assertTrue(resolver.resolve("atk-does-not-exist").isEmpty(), "unknown must not resolve");
    }

    @Test
    void aKeyWhoseOwnerWasDeletedResolvesToEmpty() {
        String rawKey = apiKeyService.create(userId, "orphan").rawKey;

        QuarkusTransaction.requiringNew().run(() -> User.deleteById(userId));

        assertTrue(resolver.resolve(rawKey).isEmpty(),
                "an orphaned key must not authenticate anyone");
    }
}
