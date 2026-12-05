package httpserver.ui;

import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

final class ViewComponents {
    private ViewComponents() {}

    static Label label(String text, String styleClass) {
        var label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    static Label endpointLabel(String address) {
        var endpoint = label(address, "endpoint");
        endpoint.getStyleClass().add("protocol");
        return endpoint;
    }

    static Region horizontalSpacer() {
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }
}
