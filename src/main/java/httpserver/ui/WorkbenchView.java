package httpserver.ui;

import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.Locale;

import static httpserver.ui.ViewComponents.label;

/** Owns navigation and retains each visited page for the life of the window. */
final class WorkbenchView extends BorderPane {
    private static final String PREVIEW_ENDPOINT = "http://127.0.0.1:45321";

    private final EnumMap<Page, Region> views = new EnumMap<>(Page.class);
    private final EnumMap<Page, ToggleButton> navigation = new EnumMap<>(Page.class);

    WorkbenchView() {
        getStyleClass().add("workbench");
        setLeft(sidebar());
        show(Page.SERVER);
    }

    private VBox sidebar() {
        var brand = label("HTTP Workbench", "brand");
        brand.setWrapText(true);
        var menu = new VBox(5);
        var selection = new ToggleGroup();
        for (Page page : Page.values()) {
            var button = new ToggleButton(page.title);
            button.setId("nav-" + page.name().toLowerCase(Locale.ROOT));
            button.setToggleGroup(selection);
            button.setMaxWidth(Double.MAX_VALUE);
            button.getStyleClass().add("nav-button");
            button.setOnAction(event -> show(page));
            navigation.put(page, button);
            menu.getChildren().add(button);
        }

        var sidebar = new VBox(27, brand, menu);
        sidebar.getStyleClass().add("sidebar");
        return sidebar;
    }

    private void show(Page page) {
        setCenter(views.computeIfAbsent(page, this::createView));
        navigation.get(page).setSelected(true);
    }

    private Region createView(Page page) {
        return switch (page) {
            case SERVER -> new ServerView(PREVIEW_ENDPOINT);
            case REQUESTS -> emptyView(page, "The request editor will appear here.");
            case LOGS -> emptyView(page, "No request or server events yet.");
            case FILES -> emptyView(page, "No serving folder selected.");
        };
    }

    private Region emptyView(Page page, String message) {
        var text = label(message, "muted");
        text.setWrapText(true);
        var placeholder = new VBox(16, label(page.title, "page-title"), text);
        placeholder.getStyleClass().add("page");
        return placeholder;
    }

    private enum Page {
        SERVER("Server"),
        REQUESTS("Requests"),
        LOGS("Logs"),
        FILES("Files");

        private final String title;

        Page(String title) {
            this.title = title;
        }
    }
}
