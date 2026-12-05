package httpserver.ui;

import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.scene.control.Button;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.Locale;

import static httpserver.ui.ViewComponents.horizontalSpacer;
import static httpserver.ui.ViewComponents.label;

/** Owns navigation and retains each visited page for the life of the window. */
final class WorkbenchView extends BorderPane {
    private static final String PREVIEW_ENDPOINT = "http://127.0.0.1:45321";
    private static final double COMPACT_NAVIGATION_WIDTH = 1060;

    private final EnumMap<Page, Region> views = new EnumMap<>(Page.class);
    private final EnumMap<Page, ToggleButton> sidebarButtons = new EnumMap<>(Page.class);
    private final EnumMap<Page, ToggleButton> compactButtons = new EnumMap<>(Page.class);

    WorkbenchView(ReadOnlyBooleanProperty fullScreen, Runnable toggleFullScreen) {
        getStyleClass().add("workbench");
        var sidebar = sidebar(fullScreenButton(fullScreen, toggleFullScreen));
        var topBar = compactNavigation(fullScreenButton(fullScreen, toggleFullScreen));
        var compact = widthProperty().lessThan(COMPACT_NAVIGATION_WIDTH);
        sidebar.visibleProperty().bind(compact.not());
        sidebar.managedProperty().bind(sidebar.visibleProperty());
        topBar.visibleProperty().bind(compact);
        topBar.managedProperty().bind(topBar.visibleProperty());
        setLeft(sidebar);
        setTop(topBar);
        show(Page.SERVER);
    }

    private VBox sidebar(Button fullScreen) {
        var brand = label("HTTP Workbench", "brand");
        brand.setWrapText(true);
        var menu = new VBox(5);
        populateNavigation(menu, sidebarButtons, "nav-");

        var spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        fullScreen.setMaxWidth(Double.MAX_VALUE);
        var sidebar = new VBox(21, brand, menu, spacer, fullScreen);
        sidebar.setId("sidebar-navigation");
        sidebar.getStyleClass().add("sidebar");
        return sidebar;
    }

    private HBox compactNavigation(Button fullScreen) {
        var menu = new HBox(4);
        populateNavigation(menu, compactButtons, "compact-nav-");
        var bar = new HBox(8, menu, horizontalSpacer(), fullScreen);
        bar.setId("compact-navigation");
        bar.getStyleClass().add("compact-navigation");
        return bar;
    }

    private void populateNavigation(Pane menu, EnumMap<Page, ToggleButton> buttons, String idPrefix) {
        var selection = new ToggleGroup();
        for (Page page : Page.values()) {
            var button = new ToggleButton(page.title);
            button.setId(idPrefix + page.name().toLowerCase(Locale.ROOT));
            button.setToggleGroup(selection);
            button.setMaxWidth(Double.MAX_VALUE);
            button.getStyleClass().add("nav-button");
            button.setOnAction(event -> show(page));
            buttons.put(page, button);
            menu.getChildren().add(button);
        }
    }

    private static Button fullScreenButton(ReadOnlyBooleanProperty fullScreen, Runnable toggleFullScreen) {
        var button = new Button();
        button.getStyleClass().add("full-screen-button");
        button.textProperty().bind(Bindings.when(fullScreen).then("Exit full screen").otherwise("Full screen"));
        button.setTooltip(new Tooltip("Toggle full screen (F11)"));
        button.setOnAction(event -> toggleFullScreen.run());
        return button;
    }

    private void show(Page page) {
        setCenter(views.computeIfAbsent(page, this::createView));
        sidebarButtons.get(page).setSelected(true);
        compactButtons.get(page).setSelected(true);
    }

    private Region createView(Page page) {
        return switch (page) {
            case SERVER -> new ServerView(PREVIEW_ENDPOINT);
            case REQUESTS -> new RequestsView(PREVIEW_ENDPOINT);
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
