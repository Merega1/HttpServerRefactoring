package httpserver.ui;

import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.nio.file.Path;

import static httpserver.ui.ViewComponents.label;

/** Browses the saved serving folder without loading directory contents on the UI thread. */
final class FilesView extends VBox {
    private final WorkbenchController controller;
    private final ListView<WorkbenchController.DirectoryEntry> entries = new ListView<>();
    private final Label location = label("", "protocol");
    private final Label feedback = label("", "muted");
    private Path current;
    private int navigationVersion;

    FilesView(WorkbenchController controller) {
        this.controller = controller;
        setId("files-view");
        setSpacing(16);
        getStyleClass().add("page");

        var up = new Button("Up");
        up.setOnAction(event -> {
            if (current != null && !current.equals(controller.activeFolderProperty().get())) {
                navigate(current.getParent());
            }
        });
        var refresh = new Button("Refresh");
        refresh.setOnAction(event -> navigate(current));
        location.setWrapText(true);
        HBox.setHgrow(location, Priority.ALWAYS);
        var toolbar = new HBox(8, up, refresh, location);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.getStyleClass().add("section-card");

        entries.setId("serving-folder-entries");
        entries.getStyleClass().add("file-list");
        entries.setPlaceholder(label("This folder is empty.", "muted"));
        entries.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(WorkbenchController.DirectoryEntry entry, boolean empty) {
                super.updateItem(entry, empty);
                setText(empty || entry == null ? null
                        : (entry.directory() ? "\u25b8  " : "    ") + entry.path().getFileName());
            }
        });
        entries.setOnMouseClicked(event -> {
            var selected = entries.getSelectionModel().getSelectedItem();
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2
                    && selected != null && selected.directory()) {
                navigate(selected.path());
            }
        });
        VBox.setVgrow(entries, Priority.ALWAYS);
        feedback.setWrapText(true);
        getChildren().addAll(label("Files", "page-title"), toolbar, feedback, entries);
        controller.activeFolderProperty().addListener((property, old, updated) -> navigate(updated));
        navigate(controller.activeFolderProperty().get());
    }

    private void navigate(Path folder) {
        if (folder == null) return;
        int version = ++navigationVersion;
        feedback.setText("Loading folder…");
        controller.list(folder, paths -> {
            if (version != navigationVersion) return;
            current = folder;
            location.setText(folder.toString());
            entries.setItems(FXCollections.observableArrayList(paths));
            feedback.setText(paths.size() + " items · Double-click a folder to open it.");
        }, error -> {
            if (version == navigationVersion) feedback.setText(error);
        });
    }
}
