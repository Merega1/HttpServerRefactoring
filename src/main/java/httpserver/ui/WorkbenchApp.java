package httpserver.ui;

import javafx.application.Application;
import javafx.stage.Stage;

import java.util.Objects;

/** JavaFX entry point for HTTP Workbench. */
public final class WorkbenchApp extends Application {
    private WorkbenchController controller;

    /** Application.init runs before the FX UI is created, on the launcher thread. */
    @Override public void init() {
        WindowStyler.loadSystemFont();
    }

    @Override
    public void start(Stage stage) {
        controller = new WorkbenchController();
        stage.setOnCloseRequest(event -> controller.close());
        new WorkbenchWindow(stage, new WorkbenchView(controller), resource("workbench.css")).show();
    }

    @Override public void stop() {
        if (controller != null) controller.close();
    }

    private static String resource(String name) {
        return Objects.requireNonNull(WorkbenchApp.class.getResource(name), name).toExternalForm();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
