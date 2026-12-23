package pl.perigee.longplaysplitter.auth;

import pl.perigee.longplaysplitter.domain.User;
import pl.perigee.longplaysplitter.service.ApiKeyService;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

/**
 * {@link BearerAuthFilter} behaviour over real HTTP, against the {@code /api/probe}
 * test endpoint.
 *
 * <p>Covers the four things the filter is responsible for: rejecting requests without a
 * usable credential, accepting the master key, accepting user-created keys, letting
 * session-authenticated requests through untouched, and honouring {@link NoBearerAuth}.
 * The probe also asserts the two side effects — {@code CurrentApiKey} and the
 * {@code longplay.api-key} request property (regression guard for 00001006).</p>
 */
@QuarkusTest
class BearerAuthFilterTest {

    private static final String ADMIN_USER = "admin";
    private static final String ADMIN_PASS = "admin";
    private static final String MASTER_TOKEN = "test-master-key";
    private static final String SESSION_COOKIE = "longplaysplitter_session";
    private static final String PROBE = "/api/probe";

    @Inject
    ApiKeyService apiKeyService;

    private String userId;
    private String username;

    @BeforeEach
    void createOwningUser() {
        userId = UUID.randomUUID().toString();
        username = "filter-" + userId;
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
    void missingAuthorizationHeaderIsRejected() {
        given()
                .redirects().follow(false)
                .when().get(PROBE)
                .then()
                .statusCode(401)
                .body("error", equalTo("UNAUTHORIZED"));
    }

    @Test
    void nonBearerAuthorizationHeaderIsRejected() {
        // With quarkus.http.auth.basic=true and proactive auth on, Quarkus's own Basic
        // mechanism answers this request before BearerAuthFilter runs, so the JSON error
        // envelope is not ours to assert here. What we can assert is that the request is
        // rejected and the challenge names Basic — i.e. the filter did not consume it.
        given()
                .redirects().follow(false)
                .header("Authorization", "Basic dXNlcjpwYXNz")
                .when().get(PROBE)
                .then()
                .statusCode(401)
                .header("WWW-Authenticate", containsStringIgnoringCase("basic"));
    }

    @Test
    void invalidTokenIsRejected() {
        given()
                .redirects().follow(false)
                .header("Authorization", "Bearer atk-not-a-real-key")
                .when().get(PROBE)
                .then()
                .statusCode(401)
                .body("error", equalTo("UNAUTHORIZED"))
                .body("message", containsString("Invalid token"));
    }

    @Test
    void masterTokenIsAcceptedAndPublished() {
        given()
                .header("Authorization", "Bearer " + MASTER_TOKEN)
                .when().get(PROBE)
                .then()
                .statusCode(200)
                .body("currentApiKeyUsername", equalTo("master"))
                .body("requestPropertyUsername", equalTo("master"))
                .body("principal", equalTo("master"))
                .body("isAdmin", equalTo(true))
                .body("authenticationScheme", equalTo("Bearer"));
    }

    @Test
    void userKeyIsAcceptedAndResolvesToItsOwner() {
        String rawKey = apiKeyService.create(userId, "filter-test").rawKey;

        given()
                .header("Authorization", "Bearer " + rawKey)
                .when().get(PROBE)
                .then()
                .statusCode(200)
                .body("currentApiKeyUsername", equalTo(username))
                .body("requestPropertyUsername", equalTo(username))
                .body("principal", equalTo(username))
                .body("isAdmin", equalTo(false));
    }

    @Test
    void sessionAuthenticatedRequestNeedsNoBearerHeader() {
        String session = given()
                .redirects().follow(false)
                .contentType("application/x-www-form-urlencoded")
                .formParam("j_username", ADMIN_USER)
                .formParam("j_password", ADMIN_PASS)
                .when().post("/j_security_check")
                .then()
                .statusCode(302)
                .extract().cookie(SESSION_COOKIE);

        // a real authenticated API endpoint (the template's /api/notes slice is gone)
        given()
                .cookie(SESSION_COOKIE, session)
                .when().get("/api/apikeys")
                .then()
                .statusCode(200);

        // A session is not a Bearer resolve, so nothing is published for it (00001006).
        given()
                .cookie(SESSION_COOKIE, session)
                .when().get(PROBE)
                .then()
                .statusCode(200)
                .body("currentApiKeyUsername", nullValue())
                .body("requestPropertyUsername", nullValue())
                .body("principal", equalTo(ADMIN_USER));
    }

    @Test
    void noBearerAuthEndpointIsExempt() {
        given()
                .when().get("/css/theme.css")
                .then()
                .statusCode(200)
                .header("Content-Type", containsString("text/css"));
    }
}
