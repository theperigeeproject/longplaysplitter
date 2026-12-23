package pl.perigee.longplaysplitter.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Plain unit tests for {@link ApiKeyService#hashKey(String)} — no CDI, no database.
 *
 * <p>The pepper is a constructor argument, so the service can be instantiated directly
 * with a known pepper and the hashing contract pinned down without booting Quarkus.</p>
 */
class ApiKeyServiceHashTest {

    private static final String RAW = "atk-0f8a1c2e-3b4d-4e5f-8a9b-0c1d2e3f4a5b";

    @Test
    void hashIsDeterministic() {
        ApiKeyService a = new ApiKeyService("pepper");
        ApiKeyService b = new ApiKeyService("pepper");

        assertEquals(a.hashKey(RAW), b.hashKey(RAW),
                "same raw key and same pepper must always hash to the same value");
    }

    @Test
    void hashIsPepperDependent() {
        String withPepperA = new ApiKeyService("pepper-a").hashKey(RAW);
        String withPepperB = new ApiKeyService("pepper-b").hashKey(RAW);

        assertNotEquals(withPepperA, withPepperB,
                "the pepper must actually participate in the digest");
    }

    @Test
    void hashIs64LowercaseHex() {
        String hash = new ApiKeyService("pepper").hashKey(RAW);

        assertEquals(64, hash.length(), "SHA-256 hex is 64 characters");
        assertTrue(hash.matches("[0-9a-f]{64}"), "expected lowercase hex, got: " + hash);
    }

    @Test
    void distinctKeysProduceDistinctHashes() {
        ApiKeyService service = new ApiKeyService("pepper");

        assertNotEquals(service.hashKey("atk-a"), service.hashKey("atk-b"));
    }

    @Test
    void hashDoesNotLeakTheRawKey() {
        String hash = new ApiKeyService("pepper").hashKey(RAW);

        assertFalse(hash.contains(RAW), "the stored hash must never contain the raw key");
        assertFalse(hash.contains("atk-"), "the stored hash must not carry the key prefix");
    }
}
