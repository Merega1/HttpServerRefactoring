package httpserver.ui;

import httpserver.http.HttpMethod;
import javafx.beans.property.SimpleBooleanProperty;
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
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;

import static httpserver.ui.ViewComponents.endpointLabel;
import static httpserver.ui.ViewComponents.horizontalSpacer;
import static httpserver.ui.ViewComponents.label;

/** Sends HTTP requests to the configured server and inspects actual responses. */
final class RequestsView extends VBox {
    private static final int RESPONSE_PREVIEW_CHARS = 64 * 1024;
    private final WorkbenchController controller;
    private final SimpleBooleanProperty sending = new SimpleBooleanProperty(false);
    private final VBox headerRows = new VBox(8);
    private final TextArea body = new TextArea();
    private final TextArea responseBody = new TextArea();
    private final GridPane responseHeaderGrid = new GridPane();
    private final Label status = label("No response yet", "status-chip");
    private final Label time = label("—", "protocol");
    private final Label size = label("—", "protocol");
    private final Label feedback = label("", "muted");
    private String fullResponseBody = "";

    RequestsView(WorkbenchController controller) {
        this.controller = controller;
        status.setId("response-status");
        responseBody.setId("response-body");
        setId("requests-view");
        setSpacing(16);
        getStyleClass().add("page");

        var heading = new HBox(12, label("Requests", "page-title"),
                horizontalSpacer(), endpointLabel(controller.endpoint()));
        heading.setAlignment(Pos.CENTER_LEFT);
        var address = (Label) heading.getChildren().get(heading.getChildren().size() - 1);
        controller.metricsProperty().addListener((property, old, current) -> address.setText(controller.endpoint()));
        controller.settingsProperty().addListener((property, old, current) -> address.setText(controller.endpoint()));

        var editors = new SplitPane(requestEditor(), responseInspector());
        editors.setId("requests-split");
        editors.getStyleClass().add("workspace-split");
        editors.setDividerPositions(0.45);
        VBox.setVgrow(editors, Priority.ALWAYS);

        feedback.setWrapText(true);
        getChildren().addAll(heading, requestBar(), feedback, editors);
    }

    private HBox requestBar() {
        var method = new ComboBox<>(FXCollections.observableArrayList(HttpMethod.values()));
        method.setId("request-method");
        method.setAccessibleText("HTTP method");
        method.setValue(HttpMethod.GET);
        method.getStyleClass().add("protocol");

        var path = new TextField("/file/");
        path.setId("request-path");
        path.setAccessibleText("Request path");
        path.setPromptText("/file/<filename>");
        path.getStyleClass().add("protocol");
        HBox.setHgrow(path, Priority.ALWAYS);

        var send = new Button("Send");
        send.setId("send-request");
        send.getStyleClass().add("primary-button");
        send.disableProperty().bind(sending.or(controller.busyProperty()));
        send.setOnAction(event -> {
            var headers = new ArrayList<WorkbenchHttpClient.Header>();
            for (var child : headerRows.getChildren()) {
                var row = (HBox) child;
                String name = ((TextField) row.getChildren().get(0)).getText();
                String value = ((TextField) row.getChildren().get(1)).getText();
                if (!name.isBlank() || !value.isBlank()) headers.add(new WorkbenchHttpClient.Header(name, value));
            }
            sending.set(true);
            feedback.setText("Sending…");
            controller.send(method.getValue(), path.getText(), headers, body.getText(), response -> {
                status.setText(response.status() + " " + response.reason());
                time.setText(response.elapsedMillis() + " ms");
                size.setText(response.bodyBytes() + " B");
                fullResponseBody = response.body();
                boolean truncated = fullResponseBody.length() > RESPONSE_PREVIEW_CHARS;
                responseBody.setText(truncated ? fullResponseBody.substring(0, RESPONSE_PREVIEW_CHARS)
                        : fullResponseBody);
                showResponseHeaders(response.headers());
                feedback.setText(truncated
                        ? "Response received. Showing the first 65,536 characters; Copy body copies the full response."
                        : "Response received.");
                sending.set(false);
            }, error -> {
                status.setText("Request failed");
                time.setText("—");
                size.setText("—");
                responseBody.clear();
                fullResponseBody = "";
                showResponseHeaders(java.util.List.of());
                feedback.setText(error);
                sending.set(false);
            });
        });

        var bar = new HBox(8, method, path, send);
        bar.getStyleClass().add("request-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    private VBox requestEditor() {
        body.setId("request-body");
        body.setPromptText("Enter a request body");
        body.setAccessibleText("Request body");
        body.getStyleClass().add("protocol");

        var tabs = new TabPane(new Tab("Headers", requestHeaders()), new Tab("Body", body));
        tabs.setId("request-editor-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);

        var pane = new VBox(12, label("Request", "section-title"), tabs);
        pane.getStyleClass().add("section-card");
        pane.setMinWidth(275);
        return pane;
    }

    private ScrollPane requestHeaders() {
        headerRows.setId("header-rows");
        addHeader(headerRows, "Accept", "text/plain");

        var add = new Button("Add header");
        add.setId("add-header");
        add.setOnAction(event -> addHeader(headerRows, "", "").requestFocus());

        var content = new VBox(12, headerRows, add);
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

        var row = new HBox(8, nameField, valueField, remove);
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

    private VBox responseInspector() {
        var details = new HBox(12, status, time, size);
        details.setAlignment(Pos.CENTER_LEFT);

        var tabs = new TabPane(new Tab("Body", responseBody()), new Tab("Headers", responseHeaders()));
        tabs.setId("response-inspector-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);

        var pane = new VBox(12, label("Response", "section-title"), details, tabs);
        pane.getStyleClass().add("section-card");
        pane.setMinWidth(300);
        return pane;
    }

    private VBox responseBody() {
        responseBody.setAccessibleText("Response body");
        responseBody.setEditable(false);
        responseBody.setWrapText(false);
        responseBody.getStyleClass().addAll("protocol", "response-body");
        VBox.setVgrow(responseBody, Priority.ALWAYS);

        var copy = new Button("Copy body");
        copy.setOnAction(event -> {
            var text = new ClipboardContent();
            text.putString(fullResponseBody);
            Clipboard.getSystemClipboard().setContent(text);
        });
        var actions = new HBox(copy);
        actions.setAlignment(Pos.CENTER_RIGHT);
        return new VBox(8, actions, responseBody);
    }

    private GridPane responseHeaders() {
        responseHeaderGrid.setHgap(16);
        responseHeaderGrid.setVgap(8);
        showResponseHeaders(java.util.List.of());
        return responseHeaderGrid;
    }

    private void showResponseHeaders(java.util.List<WorkbenchHttpClient.Header> headers) {
        responseHeaderGrid.getChildren().clear();
        responseHeaderGrid.addRow(0, label("Name", "muted"), label("Value", "muted"));
        for (int i = 0; i < headers.size(); i++) {
            var header = headers.get(i);
            var value = label(header.value(), "protocol");
            value.setWrapText(true);
            responseHeaderGrid.addRow(i + 1, label(header.name(), "protocol"), value);
        }
    }
}
