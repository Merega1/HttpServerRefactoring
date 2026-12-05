package httpserver.ui;

import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.Locale;

/** Owns navigation and retains each visited page for the life of the window. */
final class WorkbenchView extends BorderPane {
    private static final double COMPACT_NAVIGATION_WIDTH = 1060;

    private final EnumMap<Page, Region> views = new EnumMap<>(Page.class);
    private final WorkbenchController controller;
    private final EnumMap<Page, ToggleButton> sidebarButtons = new EnumMap<>(Page.class);
    private final EnumMap<Page, ToggleButton> compactButtons = new EnumMap<>(Page.class);

    WorkbenchView(WorkbenchController controller) {
        this.controller = controller;
        var sidebar = sidebar();
        var topBar = compactNavigation();
        var compact = widthProperty().lessThan(COMPACT_NAVIGATION_WIDTH);
        sidebar.visibleProperty().bind(compact.not());
        sidebar.managedProperty().bind(sidebar.visibleProperty());
        topBar.visibleProperty().bind(compact);
        topBar.managedProperty().bind(topBar.visibleProperty());
        setLeft(sidebar);
        setTop(topBar);
        show(Page.SERVER);
    }

    private VBox sidebar() {
        var sidebar = new VBox(4);
        populateNavigation(sidebar, sidebarButtons, "nav-");
        sidebar.setId("sidebar-navigation");
        sidebar.getStyleClass().add("sidebar");
        return sidebar;
    }

    private HBox compactNavigation() {
        var bar = new HBox(4);
        populateNavigation(bar, compactButtons, "compact-nav-");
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

    private void show(Page page) {
        setCenter(views.computeIfAbsent(page, this::createView));
        sidebarButtons.get(page).setSelected(true);
        compactButtons.get(page).setSelected(true);
    }

    private Region createView(Page page) {
        return switch (page) {
            case SERVER -> new ServerView(controller);
            case REQUESTS -> new RequestsView(controller);
            case LOGS -> new LogsView(controller);
            case FILES -> new FilesView(controller);
        };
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
