package httpserver.ui;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.text.Font;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;

/** JavaFX entry point for HTTP Workbench. */
public final class WorkbenchApp extends Application {
    @Override
    public void start(Stage stage) {
        loadFonts();

        var usableArea = Screen.getPrimary().getVisualBounds();
        double width = Math.min(1240, usableArea.getWidth() * 0.95);
        double height = Math.min(780, usableArea.getHeight() * 0.92);
        Runnable toggleFullScreen = () -> stage.setFullScreen(!stage.isFullScreen());
        var view = new WorkbenchView(stage.fullScreenProperty(), toggleFullScreen);
        var scene = new Scene(view, width, height);
        scene.getStylesheets().add(resource("workbench.css"));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F11), toggleFullScreen);

        stage.setTitle("HTTP Workbench");
        stage.setFullScreenExitHint("Press Esc or F11 to exit full screen");
        stage.setScene(scene);
        stage.setMinWidth(Math.min(720, width));
        stage.setMinHeight(Math.min(500, height));
        stage.show();
    }

    /** Loads the bundled fonts before the stylesheet is applied. */
    private static void loadFonts() {
        loadFont("BricolageGrotesque-Bold.ttf");
        loadFont("InstrumentSans-Regular.ttf");
        loadFont("InstrumentSans-SemiBold.ttf");
        loadFont("IBMPlexMono-Regular.ttf");
    }

    private static void loadFont(String name) {
        try (var font = WorkbenchApp.class.getResourceAsStream("fonts/" + name)) {
            Font.loadFont(Objects.requireNonNull(font, name), 14);
        } catch (IOException error) {
            throw new UncheckedIOException("Could not read " + name, error);
        }
    }

    private static String resource(String name) {
        return Objects.requireNonNull(WorkbenchApp.class.getResource(name), name).toExternalForm();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
