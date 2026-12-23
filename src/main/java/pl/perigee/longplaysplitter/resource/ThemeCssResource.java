package pl.perigee.longplaysplitter.resource;

import pl.perigee.longplaysplitter.auth.NoBearerAuth;
import pl.perigee.longplaysplitter.config.ThemeConfig;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response;

/**
 * Serves the theme as CSS custom properties, generated from {@link ThemeConfig}.
 *
 * <p>The structural stylesheet ({@code META-INF/resources/css/app.css}) and the login
 * stylesheet ({@code .../css/login.css}) only ever reference these variables, so
 * changing a colour is a one-line change in application.properties.
 *
 * <p>The CSS is assembled in Java rather than through a Thymeleaf template on purpose:
 * the project's {@code TemplateEngine} is configured for HTML with a {@code .html}
 * suffix, so a CSS template would need a second resolver and CSS template mode for
 * what is ultimately a 20-line block of {@code name: value} pairs.
 */
@Path("/css/theme.css")
@NoBearerAuth
public class ThemeCssResource {

    @Inject
    ThemeConfig theme;

    @GET
    @Produces("text/css")
    public Response css() {
        StringBuilder css = new StringBuilder(768);
        css.append("/* Generated from longplaysplitter.theme.* — do not edit by hand. */\n");
        css.append(":root {\n");

        declare(css, "--bg", theme.bg());
        declare(css, "--menu-bg", theme.menuBg());
        declare(css, "--card-bg", theme.cardBg());
        declare(css, "--surface-hover", theme.surfaceHover());
        declare(css, "--input-bg", theme.inputBg());
        declare(css, "--border", theme.border());
        declare(css, "--text", theme.text());
        declare(css, "--muted", theme.muted());
        declare(css, "--title", theme.title());
        declare(css, "--title-2", theme.titleAccent());

        declare(css, "--status-danger", theme.status().danger());
        declare(css, "--status-success", theme.status().success());
        declare(css, "--status-warning", theme.status().warning());

        declare(css, "--btn-text", theme.button().text());
        declare(css, "--btn-bg", theme.button().normal());
        declare(css, "--btn-bg-disabled", theme.button().disabled());
        declare(css, "--btn-blue", theme.button().blue());
        declare(css, "--btn-red", theme.button().red());
        declare(css, "--btn-green", theme.button().green());
        declare(css, "--btn-gold", theme.button().gold());

        css.append("}\n");

        return Response.ok(css.toString())
                .header("Cache-Control", "no-cache")
                .build();
    }

    private static void declare(StringBuilder css, String name, String value) {
        css.append("    ").append(name).append(": ").append(value).append(";\n");
    }
}
