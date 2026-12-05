package httpserver.ui;

import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/** Uses the operating system's window movement, resizing, and caption controls. */
final class WorkbenchWindow {
    private final Stage stage;

    WorkbenchWindow(Stage stage, WorkbenchView content, String stylesheet) {
        this.stage = stage;
        stage.initStyle(StageStyle.DECORATED);
        stage.setTitle("HTTP Workbench");
        var frame = new BorderPane(content);
        frame.getStyleClass().addAll("workbench", "theme-light");
        var scene = new Scene(frame);
        scene.getStylesheets().add(stylesheet);
        stage.setScene(scene);
        new WindowStyler(stage, frame).install();
    }

    /** Chooses initial bounds from the work area; Windows owns maximization and restoration. */
    void show() {
        var area = Screen.getPrimary().getVisualBounds();
        double width = area.getWidth() * 0.8;
        double height = area.getHeight() * 0.85;
        stage.setMinWidth(Math.min(720, area.getWidth()));
        stage.setMinHeight(Math.min(500, area.getHeight()));
        stage.setWidth(width);
        stage.setHeight(height);
        stage.setX(area.getMinX() + (area.getWidth() - width) / 2);
        stage.setY(area.getMinY() + (area.getHeight() - height) / 2);
        stage.show();
    }
}
