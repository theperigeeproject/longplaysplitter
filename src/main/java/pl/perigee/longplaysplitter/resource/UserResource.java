package pl.perigee.longplaysplitter.resource;

import pl.perigee.longplaysplitter.domain.User;
import pl.perigee.longplaysplitter.dto.ErrorResponse;
import io.quarkus.elytron.security.common.BcryptUtil;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import java.util.Map;

@Path("/api/users")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class UserResource {

    @Context
    SecurityContext securityContext;

    @GET
    @Path("/me")
    public Response me() {
        if (securityContext == null || securityContext.getUserPrincipal() == null) {
            return ErrorResponse.of(Response.Status.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authentication required.");
        }
        String username = securityContext.getUserPrincipal().getName();
        User user = User.findByUsername(username);
        if (user == null) {
            return ErrorResponse.of(Response.Status.NOT_FOUND, "NOT_FOUND",
                    "No user for the authenticated identity.");
        }
        return Response.ok(Map.of("id", user.id, "username", user.username, "role", user.role)).build();
    }

    /** Updates exactly one field — the body is the new password as a JSON string (ADR 16). */
    @PATCH
    @Path("/{id}/password")
    @Transactional
    public Response changePassword(@PathParam("id") String id, String newPassword) {
        if (newPassword == null || newPassword.isBlank()) {
            return ErrorResponse.of(Response.Status.BAD_REQUEST, "VALIDATION_FAILED",
                    "password is required and must not be blank.");
        }

        boolean isAdmin = securityContext != null && securityContext.isUserInRole("admin");
        if (!isAdmin) {
            String currentUsername = securityContext != null && securityContext.getUserPrincipal() != null
                    ? securityContext.getUserPrincipal().getName() : null;
            User target = User.findById(id);
            if (target == null || !target.username.equals(currentUsername)) {
                return ErrorResponse.of(Response.Status.FORBIDDEN, "FORBIDDEN",
                        "You can only change your own password.");
            }
        }

        User user = User.findById(id);
        if (user == null) {
            return ErrorResponse.of(Response.Status.NOT_FOUND, "NOT_FOUND",
                    "No user with id '" + id + "'.");
        }
        user.password = BcryptUtil.bcryptHash(newPassword);
        user.persist();
        return Response.ok(Map.of("id", user.id, "username", user.username)).build();
    }
}
