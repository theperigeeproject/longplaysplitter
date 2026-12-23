package pl.perigee.longplaysplitter.dto;

import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The one error body shape used by every endpoint and by {@code BearerAuthFilter} (ADR 17).
 *
 * <p>{@code error} is the stable, machine-readable code a client branches on;
 * {@code message} is human-readable prose that may change freely.</p>
 */
@Schema(description = "Error envelope. `error` is a stable machine-readable code; "
        + "`message` is human-readable and may change.")
public class ErrorResponse {

    @Schema(description = "Stable error code, SCREAMING_SNAKE_CASE.",
            required = true, example = "NOT_FOUND")
    public String error;

    @Schema(description = "Human-readable explanation.",
            required = true, example = "No note with id 'abc'.")
    public String message;

    public ErrorResponse() {
    }

    public ErrorResponse(String error, String message) {
        this.error = error;
        this.message = message;
    }

    /** Builds a {@link Response} carrying this envelope. */
    public static Response of(Response.Status status, String code, String message) {
        return Response.status(status).entity(new ErrorResponse(code, message)).build();
    }
}
