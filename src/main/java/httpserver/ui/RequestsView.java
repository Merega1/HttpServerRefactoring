package httpserver.ui;

import httpserver.http.HttpMethod;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.nio.charset.StandardCharsets;

import static httpserver.ui.ViewComponents.endpointLabel;
import static httpserver.ui.ViewComponents.horizontalSpacer;
import static httpserver.ui.ViewComponents.label;

/** Holds the request draft and a read-only example of the response inspector. */
final class RequestsView extends VBox {
    private static final String SAMPLE_BODY = "Hello from the server.";
    private static final int SAMPLE_BODY_BYTES = SAMPLE_BODY.getBytes(StandardCharsets.UTF_8).length;

    RequestsView(String endpoint) {
        setId("requests-view");
        setSpacing(16);
        getStyleClass().add("page");

        var heading = new HBox(12, label("Requests", "page-title"),
                label("Preview data", "preview-label"), horizontalSpacer(), endpointLabel(endpoint));
        heading.setAlignment(Pos.CENTER_LEFT);

        var editors = new SplitPane(requestEditor(), responseInspector());
        editors.setId("requests-split");
        editors.getStyleClass().add("workspace-split");
        editors.setDividerPositions(0.45);
        VBox.setVgrow(editors, Priority.ALWAYS);

        getChildren().addAll(heading, requestBar(), editors);
    }

    private static HBox requestBar() {
        var method = new ComboBox<>(FXCollections.observableArrayList(HttpMethod.values()));
        method.setId("request-method");
        method.setAccessibleText("HTTP method");
        method.setValue(HttpMethod.GET);
        method.getStyleClass().add("protocol");

        var path = new TextField("/file/demo.txt");
        path.setId("request-path");
        path.setAccessibleText("Request path");
        path.setPromptText("/file/demo.txt");
        path.getStyleClass().add("protocol");
        HBox.setHgrow(path, Priority.ALWAYS);

        var send = new Button("Send");
        send.getStyleClass().add("primary-button");
        send.setDisable(true);

        var bar = new HBox(9, method, path, send);
        bar.getStyleClass().add("request-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    private static VBox requestEditor() {
        var body = new TextArea();
        body.setId("request-body");
        body.setPromptText("Enter a request body");
        body.setAccessibleText("Request body");
        body.getStyleClass().add("protocol");

        var tabs = new TabPane(new Tab("Headers", requestHeaders()), new Tab("Body", body));
        tabs.setId("request-editor-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);

        var pane = new VBox(10, label("Request", "section-title"), tabs);
        pane.getStyleClass().add("section-card");
        pane.setMinWidth(275);
        return pane;
    }

    private static ScrollPane requestHeaders() {
        var rows = new VBox(8);
        rows.setId("header-rows");
        addHeader(rows, "Accept", "text/plain");

        var add = new Button("Add header");
        add.setId("add-header");
        add.setOnAction(event -> addHeader(rows, "", "").requestFocus());

        var content = new VBox(12, rows, add);
        var scroll = new ScrollPane(content);
        scroll.getStyleClass().add("headers-scroll");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return scroll;
    }

    /** Adds two editable fields and returns the name field for keyboard focus. */
    private static TextField addHeader(VBox rows, String name, String value) {
        var nameField = headerField(name, "Header name");
        var valueField = headerField(value, "Header value");
        var remove = new Button("×");
        remove.setAccessibleText("Remove header");
        remove.setTooltip(new Tooltip("Remove header"));

        var row = new HBox(7, nameField, valueField, remove);
        row.setAlignment(Pos.CENTER_LEFT);
        remove.setOnAction(event -> rows.getChildren().remove(row));
        rows.getChildren().add(row);
        return nameField;
    }

    private static TextField headerField(String value, String description) {
        var field = new TextField(value);
        field.setAccessibleText(description);
        field.setPromptText(description);
        field.setMinWidth(0);
        field.setPrefColumnCount(10);
        field.getStyleClass().add("protocol");
        HBox.setHgrow(field, Priority.ALWAYS);
        return field;
    }

    private static VBox responseInspector() {
        var time = label("12 ms", "protocol");
        var size = label(SAMPLE_BODY_BYTES + " B", "protocol");
        var details = new HBox(13, label("200 OK", "status-chip"), time, size);
        details.setAlignment(Pos.CENTER_LEFT);

        var tabs = new TabPane(new Tab("Body", responseBody()), new Tab("Headers", responseHeaders()));
        tabs.setId("response-inspector-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);

        var pane = new VBox(10, label("Response", "section-title"), details, tabs);
        pane.getStyleClass().add("section-card");
        pane.setMinWidth(300);
        return pane;
    }

    private static VBox responseBody() {
        var body = new TextArea(SAMPLE_BODY);
        body.setAccessibleText("Response body");
        body.setEditable(false);
        body.setWrapText(true);
        body.getStyleClass().addAll("protocol", "response-body");
        VBox.setVgrow(body, Priority.ALWAYS);

        var copy = new Button("Copy body");
        copy.setOnAction(event -> {
            var text = new ClipboardContent();
            text.putString(body.getText());
            Clipboard.getSystemClipboard().setContent(text);
        });
        var actions = new HBox(copy);
        actions.setAlignment(Pos.CENTER_RIGHT);
        return new VBox(8, actions, body);
    }

    private static GridPane responseHeaders() {
        var headers = new GridPane();
        headers.setHgap(16);
        headers.setVgap(9);
        headers.addRow(0, label("Name", "muted"), label("Value", "muted"));
        headers.addRow(1, label("Content-Type", "protocol"), label("text/plain; charset=UTF-8", "protocol"));
        headers.addRow(2, label("Content-Length", "protocol"), label(Integer.toString(SAMPLE_BODY_BYTES), "protocol"));
        return headers;
    }
}
