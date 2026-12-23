package pl.perigee.longplaysplitter.resource;

import pl.perigee.longplaysplitter.domain.ApiKey;
import pl.perigee.longplaysplitter.domain.User;
import pl.perigee.longplaysplitter.dto.ErrorResponse;
import pl.perigee.longplaysplitter.service.ApiKeyService;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import java.util.List;
import java.util.Map;

@Path("/api/apikeys")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ApiKeyResource {

    @Inject
    ApiKeyService service;

    @Context
    SecurityContext securityContext;

    @GET
    public Response list() {
        String userId = getCurrentUserId();
        if (userId == null) {
            return ErrorResponse.of(Response.Status.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authentication required.");
        }
        List<ApiKey> keys = service.findByUserId(userId);
        var result = keys.stream()
                .map(k -> Map.of("id", k.id, "name", k.name))
                .toList();
        return Response.ok(result).build();
    }

    @POST
    @Transactional
    public Response create(Map<String, Object> body) {
        String userId = getCurrentUserId();
        if (userId == null) {
            return ErrorResponse.of(Response.Status.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authentication required.");
        }
        String name = body == null ? null : (String) body.get("name");
        if (name == null || name.isBlank()) {
            return ErrorResponse.of(Response.Status.BAD_REQUEST, "VALIDATION_FAILED",
                    "name is required and must not be blank.");
        }
        ApiKeyService.CreateResult result = service.create(userId, name);
        return Response.status(Response.Status.CREATED)
                .entity(Map.of(
                        "id", result.apiKey.id,
                        "name", result.apiKey.name,
                        "key", result.rawKey
                ))
                .build();
    }

    @DELETE
    @Path("/{id}")
    @Transactional
    public Response delete(@PathParam("id") String id) {
        String userId = getCurrentUserId();
        if (userId == null) {
            return ErrorResponse.of(Response.Status.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authentication required.");
        }
        if (service.deleteById(id, userId)) {
            return Response.noContent().build();
        }
        return ErrorResponse.of(Response.Status.NOT_FOUND, "NOT_FOUND",
                "No API key with id '" + id + "' owned by the current user.");
    }

    private String getCurrentUserId() {
        if (securityContext == null || securityContext.getUserPrincipal() == null) {
            return null;
        }
        String username = securityContext.getUserPrincipal().getName();
        User user = User.findByUsername(username);
        return user != null ? user.id : null;
    }
}
