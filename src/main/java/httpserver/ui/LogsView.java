package httpserver.ui;

import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import static httpserver.ui.ViewComponents.label;

/** Displays recent real server events, including the previous application's log. */
final class LogsView extends VBox {
    LogsView(WorkbenchController controller) {
        setId("logs-view");
        setSpacing(16);
        getStyleClass().add("page");

        Label count = label("0 events", "muted");
        var heading = new HBox(12, label("Logs", "page-title"), ViewComponents.horizontalSpacer(), count);
        heading.setAlignment(Pos.CENTER_LEFT);
        var history = new ListView<>(controller.events());
        history.setId("server-events");
        history.getStyleClass().addAll("event-list", "protocol");
        history.setPlaceholder(label("Server activity will appear here.", "muted"));
        VBox.setVgrow(history, Priority.ALWAYS);
        controller.events().addListener((ListChangeListener<String>) change -> {
            count.setText(controller.events().size() + " recent events");
            if (!controller.events().isEmpty()) history.scrollTo(controller.events().size() - 1);
        });
        count.setText(controller.events().size() + " recent events");
        getChildren().addAll(heading, history);
    }
}
