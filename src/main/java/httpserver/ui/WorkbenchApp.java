package httpserver.ui;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.text.Font;
import javafx.stage.Stage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;

/** JavaFX entry point for HTTP Workbench. */
public final class WorkbenchApp extends Application {
    @Override
    public void start(Stage stage) {
        loadFonts();
        var scene = new Scene(new WorkbenchView(), 1240, 780);
        scene.getStylesheets().add(resource("workbench.css"));

        stage.setTitle("HTTP Workbench");
        stage.setScene(scene);
        stage.setMinWidth(1000);
        stage.setMinHeight(650);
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
