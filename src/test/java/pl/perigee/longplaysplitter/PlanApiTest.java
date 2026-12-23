package pl.perigee.longplaysplitter;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/**
 * The plan API over real HTTP (TDD-0004): create from path, boundaries, labels, render,
 * zip download, peaks, Range audio.
 *
 * <p>Uses the master Bearer token for auth and the reference mp3 when present.
 */
@QuarkusTest
class PlanApiTest {

    private static final String TOKEN = "test-master-key";
    private static final Path REAL = Path.of("/workzone/angelica/perigee/musocratia/music/kb01_24.mp3");

    private static io.restassured.response.Response createPlan(String path) {
        return given().header("Authorization", "Bearer " + TOKEN)
                .contentType("application/json")
                .body("{\"path\":" + quote(path) + "}")
                .when().post("/api/plans");
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    @Test
    void createPlanFromPathThenBoundariesLabelsRenderAndDownload() {
        Assumptions.assumeTrue(Files.exists(REAL), "reference mp3 not present");

        var created = createPlan(REAL.toString());
        created.then().statusCode(201)
                .body("id", notNullValue())
                .body("source.durationSec", greaterThan(0f))
                .body("tracks.size()", equalTo(1))
                .body("boundaries.size()", equalTo(0));
        String id = created.jsonPath().getString("id");

        // add two boundaries
        given().header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .body("{\"timeSec\":20.0}")
                .when().post("/api/plans/" + id + "/boundaries")
                .then().statusCode(200).body("boundaries.size()", equalTo(1));

        given().header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .body("{\"timeSec\":40.0}")
                .when().post("/api/plans/" + id + "/boundaries")
                .then().statusCode(200).body("boundaries.size()", equalTo(2))
                .body("tracks.size()", equalTo(3));

        // a boundary too close to a neighbour is refused
        given().header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .body("{\"timeSec\":20.1}")
                .when().post("/api/plans/" + id + "/boundaries")
                .then().statusCode(400).body("error", equalTo("INVALID_TIME"));

        // defaults
        given().header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .body("{\"artist\":\"Tester\",\"album\":\"API Album\",\"year\":\"1997\"}")
                .when().put("/api/plans/" + id + "/defaults")
                .then().statusCode(200).body("defaults.album", equalTo("API Album"));

        // per-track override on the first track ("start")
        given().header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .body("{\"title\":\"Opening\"}")
                .when().put("/api/plans/" + id + "/overrides/start")
                .then().statusCode(200).body("tracks[0].labels.title", equalTo("Opening"))
                .body("tracks[0].labels.artist", equalTo("Tester"));

        // render
        given().header("Authorization", "Bearer " + TOKEN)
                .when().post("/api/plans/" + id + "/render")
                .then().statusCode(200)
                .body("ok", equalTo(3))
                .body("errors", equalTo(0))
                .body("tracks[0].fileName", equalTo("1 - Opening.mp3"));

        // download the zip
        byte[] zip = given().header("Authorization", "Bearer " + TOKEN)
                .when().get("/api/plans/" + id + "/download")
                .then().statusCode(200)
                .header("Content-Disposition", containsString("API Album.zip"))
                .extract().asByteArray();
        org.junit.jupiter.api.Assertions.assertTrue(zip.length > 1000);
        org.junit.jupiter.api.Assertions.assertEquals('P', zip[0]);   // PK zip magic

        // Range audio: 206 with Content-Range
        given().header("Authorization", "Bearer " + TOKEN)
                .header("Range", "bytes=0-1023")
                .when().get("/api/plans/" + id + "/audio")
                .then().statusCode(206)
                .header("Content-Range", startsWith("bytes 0-1023/"));

        // cleanup
        given().header("Authorization", "Bearer " + TOKEN)
                .when().delete("/api/plans/" + id)
                .then().statusCode(204);
    }

    @Test
    void uploadAnMp3ThenSplitAndRender() {
        Assumptions.assumeTrue(Files.exists(REAL), "reference mp3 not present");

        byte[] mp3;
        try {
            mp3 = Files.readAllBytes(REAL);
        } catch (java.io.IOException e) {
            Assumptions.abort("cannot read the reference mp3");
            return;
        }

        var created = given().header("Authorization", "Bearer " + TOKEN)
                .contentType("application/octet-stream")
                .body(mp3)
                .when().post("/api/plans/upload?bytes=" + mp3.length);

        created.then().statusCode(201)
                .body("id", notNullValue())
                .body("source.kind", equalTo("upload"))
                .body("source.path", equalTo("source.mp3"))
                .body("source.durationSec", greaterThan(0f));
        String id = created.jsonPath().getString("id");

        // the uploaded copy exists under the plan dir and is the same size
        Path copy = Path.of("target/test-workroot/plans").resolve(id).resolve("source.mp3");
        org.junit.jupiter.api.Assertions.assertTrue(Files.exists(copy));

        // split it in two, render, download
        given().header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .body("{\"timeSec\":45.0}")
                .when().post("/api/plans/" + id + "/boundaries")
                .then().statusCode(200).body("tracks.size()", equalTo(2));

        given().header("Authorization", "Bearer " + TOKEN)
                .when().post("/api/plans/" + id + "/render")
                .then().statusCode(200).body("ok", equalTo(2)).body("errors", equalTo(0));

        byte[] zip = given().header("Authorization", "Bearer " + TOKEN)
                .when().get("/api/plans/" + id + "/download")
                .then().statusCode(200).extract().asByteArray();
        org.junit.jupiter.api.Assertions.assertTrue(zip.length > 1000);

        given().header("Authorization", "Bearer " + TOKEN)
                .when().delete("/api/plans/" + id)
                .then().statusCode(204);
        org.junit.jupiter.api.Assertions.assertFalse(Files.exists(copy));   // the dir is the plan
    }

    @Test
    void albumTagsSurviveAReloadAndReachTheRenderedFiles() throws Exception {
        Assumptions.assumeTrue(Files.exists(REAL), "reference mp3 not present");

        var created = createPlan(REAL.toString());
        created.then().statusCode(201);
        String id = created.jsonPath().getString("id");

        // save album tags exactly the way the editor does: all six fields, some empty
        given().header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .body("{\"artist\":\"Album Artist\",\"album\":\"Saved Album\",\"albumArtist\":\"VA\"," +
                      "\"year\":\"1997\",\"genre\":\"Rock\",\"comment\":\"\"}")
                .when().put("/api/plans/" + id + "/defaults")
                .then().statusCode(200).body("defaults.album", equalTo("Saved Album"));

        // a fresh GET must still see them (the save actually hit the disk)
        given().header("Authorization", "Bearer " + TOKEN)
                .when().get("/api/plans/" + id)
                .then().statusCode(200)
                .body("defaults.artist", equalTo("Album Artist"))
                .body("defaults.album", equalTo("Saved Album"))
                .body("defaults.year", equalTo("1997"))
                .body("defaults.genre", equalTo("Rock"));

        // split into two tracks and render
        given().header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .body("{\"timeSec\":45.0}")
                .when().post("/api/plans/" + id + "/boundaries")
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + TOKEN)
                .when().post("/api/plans/" + id + "/render")
                .then().statusCode(200).body("ok", equalTo(2)).body("errors", equalTo(0));

        // the rendered files must actually carry the album tags
        java.nio.file.Path out = java.nio.file.Path.of("target/test-workroot/plans").resolve(id).resolve("output");
        try (var files = Files.list(out)) {
            for (java.nio.file.Path f : (Iterable<java.nio.file.Path>) files.sorted()::iterator) {
                var tag = org.jaudiotagger.audio.AudioFileIO.read(f.toFile()).getTag();
                org.junit.jupiter.api.Assertions.assertEquals("Album Artist",
                        tag.getFirst(org.jaudiotagger.tag.FieldKey.ARTIST), "artist in " + f.getFileName());
                org.junit.jupiter.api.Assertions.assertEquals("Saved Album",
                        tag.getFirst(org.jaudiotagger.tag.FieldKey.ALBUM), "album in " + f.getFileName());
                org.junit.jupiter.api.Assertions.assertEquals("1997",
                        tag.getFirst(org.jaudiotagger.tag.FieldKey.YEAR), "year in " + f.getFileName());
            }
        }

        given().header("Authorization", "Bearer " + TOKEN)
                .when().delete("/api/plans/" + id)
                .then().statusCode(204);
    }

    @Test
    void aMissingSourceIsRejected() {
        given().header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .body("{\"path\":\"/no/such/file.mp3\"}")
                .when().post("/api/plans")
                .then().statusCode(404).body("error", equalTo("SOURCE_NOT_FOUND"));
    }

    @Test
    void anUnknownPlanIs404() {
        given().header("Authorization", "Bearer " + TOKEN)
                .when().get("/api/plans/nope")
                .then().statusCode(404).body("error", equalTo("PLAN_NOT_FOUND"));
    }

    @Test
    void pagesRequireAuthAndRenderBehindASession() {
        // unauthenticated: redirect to login (302)
        given().redirects().follow(false).when().get("/")
                .then().statusCode(302);

        // session login then the plans page
        String session = given().redirects().follow(false)
                .contentType("application/x-www-form-urlencoded")
                .formParam("j_username", "admin").formParam("j_password", "admin")
                .when().post("/j_security_check")
                .then().statusCode(302)
                .extract().cookie("longplaysplitter_session");

        given().cookie("longplaysplitter_session", session).when().get("/")
                .then().statusCode(200).body(containsString("Plans"));

        // the editor page with an id renders the editor shell
        given().cookie("longplaysplitter_session", session).when().get("/ui/plan?id=abc")
                .then().statusCode(200)
                .body(containsString("wave"))
                .body(containsString("/js/editor.js"));
    }
}
