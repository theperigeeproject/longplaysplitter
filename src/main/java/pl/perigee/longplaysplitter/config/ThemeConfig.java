package pl.perigee.longplaysplitter.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Theme colours, bound from {@code longplay.theme.*} in application.properties.
 *
 * <p>Every value is optional — the defaults below reproduce the stock dark theme.
 * They are served as CSS custom properties by
 * {@link pl.perigee.longplaysplitter.resource.ThemeCssResource} at {@code /css/theme.css};
 * the structural stylesheet ({@code META-INF/resources/css/app.css}) only ever
 * references those variables. Re-theming is therefore a config change, not a code
 * change.
 *
 * <p>Values are raw CSS colour strings — anything the browser accepts works
 * ({@code #rrggbb}, {@code rgb(...)}, {@code hsl(...)}, a named colour).
 */
@ConfigMapping(prefix = "longplaysplitter.theme")
public interface ThemeConfig {

    /** Page background. */
    @WithDefault("#0f1318")
    String bg();

    /** Sidebar / navigation background. */
    @WithDefault("#0b0e12")
    String menuBg();

    /** Card and panel background. */
    @WithDefault("#171d24")
    String cardBg();

    /** Hover background for menu entries, table rows and other surfaces. */
    @WithDefault("#1e2630")
    String surfaceHover();

    /** Background of text inputs, textareas and code blocks. */
    @WithDefault("#0c1016")
    String inputBg();

    /** Border colour for cards, tables, inputs and dividers. */
    @WithDefault("#2a3442")
    String border();

    /** Default font colour. */
    @WithDefault("#e2e8f0")
    String text();

    /** Muted font colour for secondary text, labels and hints. */
    @WithDefault("#8899aa")
    String muted();

    /** Title / brand colour (the bluish app name and links). */
    @WithDefault("#6cb4ee")
    String title();

    /** Second colour of the brand gradient; also used for revealed API keys. */
    @WithDefault("#5eead4")
    String titleAccent();

    Status status();

    Button button();

    /** Foreground colours for status pills, error boxes and other semantic accents. */
    interface Status {

        @WithDefault("#f87171")
        String danger();

        @WithDefault("#4ade80")
        String success();

        @WithDefault("#fbbf24")
        String warning();
    }

    /** Button colours. {@code normal} is the default (neutral) button background. */
    interface Button {

        /** Button font colour, shared by every variant. */
        @WithDefault("#e2e8f0")
        String text();

        /** Default (neutral) button background. */
        @WithDefault("#1e2630")
        String normal();

        /** Background of disabled buttons. */
        @WithDefault("#141a21")
        String disabled();

        @WithDefault("#1a3a5c")
        String blue();

        @WithDefault("#4a1a1a")
        String red();

        @WithDefault("#1a3d2a")
        String green();

        @WithDefault("#4a3a1a")
        String gold();
    }
}
