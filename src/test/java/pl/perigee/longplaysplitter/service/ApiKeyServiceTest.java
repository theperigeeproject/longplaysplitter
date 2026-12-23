package pl.perigee.longplaysplitter.service;

import pl.perigee.longplaysplitter.domain.ApiKey;
import pl.perigee.longplaysplitter.domain.User;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ApiKeyService} against the real (in-memory, test-profile) database.
 *
 * <p>Each test gets its own throw-away user, so the shared Quarkus test application and
 * its H2 instance can be reused without tests stepping on each other.</p>
 */
@QuarkusTest
class ApiKeyServiceTest {

    @Inject
    ApiKeyService service;

    private String userId;

    @BeforeEach
    void createOwningUser() {
        userId = UUID.randomUUID().toString();
        String id = userId;
        QuarkusTransaction.requiringNew().run(() -> {
            User user = User.create("keytest-" + id, "not-a-real-hash", "user");
            user.id = id;
            user.persist();
        });
    }

    @AfterEach
    void deleteOwningUser() {
        String id = userId;
        QuarkusTransaction.requiringNew().run(() -> {
            ApiKey.delete("userId", id);
            User.deleteById(id);
        });
    }

    @Test
    void createReturnsARawKeyAndPersistsOnlyItsHash() {
        ApiKeyService.CreateResult result = service.create(userId, "ci");

        assertNotNull(result.apiKey.id, "the entity must get an id");
        assertTrue(result.rawKey.startsWith("atk-"), "raw key must carry the atk- prefix");
        assertEquals(userId, result.apiKey.userId);
        assertEquals("ci", result.apiKey.name);
        assertEquals(service.hashKey(result.rawKey), result.apiKey.keyHash,
                "the entity must store the hash of the raw key");
        assertNotEquals(result.rawKey, result.apiKey.keyHash,
                "the raw key must never be stored as-is");
    }

    @Test
    void createdKeyRoundTripsThroughItsHash() {
        ApiKeyService.CreateResult result = service.create(userId, "round-trip");

        ApiKey found = service.findByKeyHash(service.hashKey(result.rawKey));

        assertNotNull(found, "hashKey(rawKey) must find the key that create() made");
        assertEquals(result.apiKey.id, found.id);
    }

    @Test
    void findByUserIdListsOnlyThatUsersKeys() {
        service.create(userId, "first");
        service.create(userId, "second");

        List<ApiKey> keys = service.findByUserId(userId);

        assertEquals(2, keys.size());
        assertTrue(keys.stream().allMatch(k -> k.userId.equals(userId)));
    }

    @Test
    void deleteByIdRefusesAKeyOwnedBySomeoneElse() {
        ApiKeyService.CreateResult result = service.create(userId, "mine");

        boolean deleted = service.deleteById(result.apiKey.id, "some-other-user");

        assertFalse(deleted, "a key must not be deletable by a different user");
        assertNotNull(ApiKey.findById(result.apiKey.id), "the key must survive the attempt");
    }

    @Test
    void deleteByIdRemovesTheOwnersKey() {
        ApiKeyService.CreateResult result = service.create(userId, "mine");

        boolean deleted = service.deleteById(result.apiKey.id, userId);

        assertTrue(deleted);
        assertNull(ApiKey.findById(result.apiKey.id), "the key must be gone");
    }

    @Test
    void deleteByIdReturnsFalseForAnUnknownId() {
        assertFalse(service.deleteById(UUID.randomUUID().toString(), userId));
    }
}
