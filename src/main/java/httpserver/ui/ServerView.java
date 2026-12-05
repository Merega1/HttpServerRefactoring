package httpserver.ui;

import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.AreaChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.beans.binding.Bindings;

import static httpserver.ui.ViewComponents.endpointLabel;
import static httpserver.ui.ViewComponents.horizontalSpacer;
import static httpserver.ui.ViewComponents.label;

/** Displays live server metrics and settings for the next start. */
final class ServerView extends ScrollPane {
    private final WorkbenchController controller;

    ServerView(WorkbenchController controller) {
        this.controller = controller;
        setId("server-view");
        getStyleClass().add("page-scroll");
        setFitToWidth(true);
        setFitToHeight(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        var dashboard = dashboard();
        var page = new VBox(20, heading(), dashboard);
        page.getStyleClass().add("page");
        VBox.setVgrow(dashboard, Priority.ALWAYS);
        setContent(page);
    }

    private HBox heading() {
        var start = new Button("Start");
        start.setId("start-server");
        start.getStyleClass().add("primary-button");
        start.setOnAction(event -> controller.start());
        start.disableProperty().bind(Bindings.createBooleanBinding(
                () -> controller.busyProperty().get() || controller.metricsProperty().get().state()
                        != httpserver.server.HttpServer.State.STOPPED,
                controller.busyProperty(), controller.metricsProperty()));
        var stop = new Button("Stop");
        stop.setId("stop-server");
        stop.setOnAction(event -> controller.stop());
        stop.disableProperty().bind(Bindings.createBooleanBinding(
                () -> controller.busyProperty().get() || controller.metricsProperty().get().state()
                        != httpserver.server.HttpServer.State.RUNNING,
                controller.busyProperty(), controller.metricsProperty()));

        var state = label("Stopped", "status-chip");
        var address = endpointLabel(controller.endpoint());
        controller.metricsProperty().addListener((property, before, current) -> {
            state.setText(current.state() == httpserver.server.HttpServer.State.RUNNING ? "Running" : "Stopped");
            if (current.state() == httpserver.server.HttpServer.State.RUNNING) {
                state.getStyleClass().remove("status-idle");
            } else if (!state.getStyleClass().contains("status-idle")) {
                state.getStyleClass().add("status-idle");
            }
            address.setText(controller.endpoint());
        });
        state.getStyleClass().add("status-idle");
        controller.settingsProperty().addListener((property, before, current) -> address.setText(controller.endpoint()));

        var header = new HBox(12, label("Server", "page-title"),
                horizontalSpacer(), state, address, start, stop);
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private ResponsiveDashboard dashboard() {
        var traffic = trafficPanel();
        var overview = new VBox(16, metrics(), traffic);
        overview.setMinWidth(0);
        VBox.setVgrow(traffic, Priority.ALWAYS);

        return new ResponsiveDashboard(overview, configuration());
    }

    private MetricCards metrics() {
        var workers = capacity("Busy workers", controller.metricsProperty().get().maxWorkers());
        var queue = capacity("Queued connections", controller.metricsProperty().get().queueCapacity());
        var rate = metric("Requests/sec", "0");
        var uptime = metric("Uptime", "00m 00s");
        var total = metric("Total requests", "0");
        var rejected = metric("Rejected connections", "0");
        controller.metricsProperty().addListener((property, old, current) -> {
            updateCapacity(workers, current.busyWorkers(), current.maxWorkers());
            updateCapacity(queue, current.queuedConnections(), current.queueCapacity());
            ((Label) uptime.getChildren().get(1)).setText(formatUptime(current.uptimeMillis()));
            ((Label) total.getChildren().get(1)).setText(Long.toString(current.requests()));
            ((Label) rejected.getChildren().get(1)).setText(Long.toString(current.rejectedConnections()));
        });
        controller.requestsPerSecondProperty().addListener((property, old, current) ->
                ((Label) rate.getChildren().get(1)).setText(current.toString()));
        return new MetricCards(workers, queue, rate, uptime, total, rejected);
    }

    private static VBox metric(String description, String value) {
        var title = label(description, "metric-label");
        title.setWrapText(true);
        var number = label(value, "metric-value");
        number.getStyleClass().add("protocol");
        var card = new VBox(8, title, number);
        card.getStyleClass().add("metric-card");
        return card;
    }

    private static VBox capacity(String description, int limit) {
        var card = metric(description, "0 / " + limit);
        var gauge = new ProgressBar(0);
        gauge.setAccessibleText(description + " 0 of " + limit);
        gauge.setMaxWidth(Double.MAX_VALUE);
        gauge.getStyleClass().add("capacity-gauge");
        card.getChildren().add(gauge);
        return card;
    }

    private static void updateCapacity(VBox card, int count, int limit) {
        ((Label) card.getChildren().get(1)).setText(count + " / " + limit);
        var gauge = (ProgressBar) card.getChildren().get(2);
        gauge.setProgress(limit == 0 ? 0 : (double) count / limit);
        gauge.setAccessibleText(((Label) card.getChildren().get(0)).getText() + " " + count + " of " + limit);
    }

    private static String formatUptime(long millis) {
        long seconds = millis / 1000;
        return String.format("%02dh %02dm", seconds / 3600, seconds / 60 % 60)
                + String.format(" %02ds", seconds % 60);
    }

    private VBox trafficPanel() {
        var heading = new HBox(8, label("Request rate", "section-title"),
                horizontalSpacer(), label("Last 60 seconds", "muted"));
        heading.setAlignment(Pos.CENTER_LEFT);

        var time = new NumberAxis(-60, 0, 15);
        var rate = new NumberAxis();
        rate.setLowerBound(0);
        var chart = new AreaChart<Number, Number>(time, rate);
        chart.setId("request-rate-chart");
        chart.setAccessibleText("Measured requests per second over the last minute");
        chart.setMinWidth(0);
        chart.setMinHeight(230);
        chart.setPrefHeight(330);
        chart.setLegendVisible(false);
        chart.setAnimated(false);
        chart.setCreateSymbols(false);
        chart.setVerticalGridLinesVisible(false);

        var points = new XYChart.Series<Number, Number>();
        chart.getData().add(points);
        controller.metricsProperty().addListener((property, previous, current) -> {
            if (previous.state() != httpserver.server.HttpServer.State.RUNNING
                    && current.state() == httpserver.server.HttpServer.State.RUNNING) {
                points.getData().clear();
            }
        });
        controller.sampleNumberProperty().addListener((property, old, current) -> {
            for (var point : points.getData()) point.setXValue(point.getXValue().intValue() - 1);
            points.getData().removeIf(point -> point.getXValue().intValue() < -59);
            points.getData().add(new XYChart.Data<>(0, controller.requestsPerSecondProperty().get()));
        });
        VBox.setVgrow(chart, Priority.ALWAYS);

        var panel = new VBox(12, heading, chart);
        panel.getStyleClass().add("section-card");
        return panel;
    }

    private VBox configuration() {
        WorkbenchSettings saved = controller.settingsProperty().get();
        var numbers = new GridPane();
        numbers.setHgap(12);
        numbers.setVgap(12);
        var port = addNumber(numbers, 0, "Port", "port", saved.port());
        var workers = addNumber(numbers, 1, "Max workers", "workers", saved.workers());
        var queue = addNumber(numbers, 2, "Queue capacity", "queue-capacity", saved.queueCapacity());
        var limit = addNumber(numbers, 3, "Requests/min per IP", "rate-limit", saved.requestsPerMinute());

        var root = new TextField(saved.folder().toString());
        root.setId("serving-folder");
        root.setPromptText("Choose a folder");
        root.setMinWidth(0);
        var rootLabel = new Label("Serving folder");
        rootLabel.setLabelFor(root);
        var browse = new Button("Browse");
        browse.setMinWidth(Region.USE_PREF_SIZE);
        browse.setOnAction(event -> {
            var chooser = new DirectoryChooser();
            chooser.setTitle("Choose the serving folder");
            var selected = chooser.showDialog(getScene().getWindow());
            if (selected != null) {
                root.setText(selected.getAbsolutePath());
            }
        });
        HBox.setHgrow(root, Priority.ALWAYS);
        var folder = new VBox(8, rootLabel, new HBox(8, root, browse));
        numbers.disableProperty().bind(controller.busyProperty());
        folder.disableProperty().bind(controller.busyProperty());
        controller.settingsProperty().addListener((property, previous, current) -> {
            port.setText(Integer.toString(current.port()));
            workers.setText(Integer.toString(current.workers()));
            queue.setText(Integer.toString(current.queueCapacity()));
            limit.setText(Integer.toString(current.requestsPerMinute()));
            root.setText(current.folder().toString());
        });

        var save = new Button("Save for next start");
        save.setId("save-settings");
        save.getStyleClass().add("primary-button");
        save.setMaxWidth(Double.MAX_VALUE);
        save.disableProperty().bind(controller.busyProperty());
        save.setOnAction(event -> {
            try {
                if (root.getText().isBlank()) throw new IllegalArgumentException("Choose a serving folder");
                controller.save(new WorkbenchSettings(Integer.parseInt(port.getText()),
                        Integer.parseInt(workers.getText()), Integer.parseInt(queue.getText()),
                        Integer.parseInt(limit.getText()), java.nio.file.Path.of(root.getText())));
            } catch (IllegalArgumentException error) {
                controller.noticeProperty().set("Invalid settings: " + error.getMessage());
            }
        });

        var notice = label("", "muted");
        notice.setWrapText(true);
        notice.textProperty().bind(controller.noticeProperty());

        var configuration = new VBox(16, label("Configuration", "section-title"), numbers, folder, save, notice);
        configuration.getStyleClass().addAll("section-card", "configuration-panel");
        return configuration;
    }

    private static TextField addNumber(GridPane grid, int row, String caption, String id, int value) {
        var field = new TextField(Integer.toString(value));
        field.setId(id);
        field.setPrefColumnCount(5);
        field.setMaxWidth(Double.MAX_VALUE);
        field.getStyleClass().add("protocol");
        field.setTextFormatter(new TextFormatter<>(change ->
                change.getControlNewText().matches("[0-9]*") ? change : null));

        var label = new Label(caption);
        label.setLabelFor(field);
        GridPane.setHgrow(field, Priority.ALWAYS);
        grid.addRow(row, label, field);
        return field;
    }

    /** Places configuration below the overview when the available width is narrow. */
    private static final class ResponsiveDashboard extends Pane {
        private static final double GAP = 16;

        private final VBox overview;
        private final VBox configuration;

        private ResponsiveDashboard(VBox overview, VBox configuration) {
            super(overview, configuration);
            this.overview = overview;
            this.configuration = configuration;
            setMinWidth(0);
        }

        @Override
        public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override
        protected double computePrefWidth(double height) {
            return overview.prefWidth(-1) + GAP + configuration.prefWidth(-1);
        }

        @Override
        protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }

        @Override
        protected double computePrefHeight(double width) {
            double available = width < 0 ? computePrefWidth(-1) : width;
            if (hasTwoColumns(available)) {
                double sideWidth = configuration.prefWidth(-1);
                return Math.max(overview.prefHeight(available - GAP - sideWidth),
                        configuration.prefHeight(sideWidth));
            }
            return overview.prefHeight(available) + GAP + configuration.prefHeight(available);
        }

        @Override
        protected void layoutChildren() {
            double width = getWidth();
            if (hasTwoColumns(width)) {
                double sideWidth = configuration.prefWidth(-1);
                double mainWidth = width - GAP - sideWidth;
                overview.resizeRelocate(0, 0, mainWidth, Math.max(getHeight(), overview.prefHeight(mainWidth)));
                configuration.resizeRelocate(mainWidth + GAP, 0, sideWidth, configuration.prefHeight(sideWidth));
            } else {
                double mainHeight = overview.prefHeight(width);
                overview.resizeRelocate(0, 0, width, mainHeight);
                configuration.resizeRelocate(0, mainHeight + GAP, width, configuration.prefHeight(width));
            }
        }

        private boolean hasTwoColumns(double width) {
            return width >= overview.prefWidth(-1) + GAP + configuration.prefWidth(-1);
        }
    }

    /** Measures the rows for the available width before positioning the cards. */
    private static final class MetricCards extends Pane {
        private static final double GAP = 12;
        private static final double CARD_HEIGHT = 92;
        private static final double WIDE_WIDTH = 650;

        private MetricCards(Node... cards) {
            super(cards);
            setMinWidth(0);
        }

        @Override
        public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override
        protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }

        @Override
        protected double computePrefHeight(double width) {
            int columns = columns(width);
            int rows = (getManagedChildren().size() + columns - 1) / columns;
            return rows * CARD_HEIGHT + Math.max(0, rows - 1) * GAP;
        }

        @Override
        protected double computePrefWidth(double height) {
            return WIDE_WIDTH;
        }

        @Override
        protected void layoutChildren() {
            int columns = columns(getWidth());
            double columnWidth = Math.max(0, (getWidth() - (columns - 1) * GAP) / columns);
            var cards = getManagedChildren();
            for (int index = 0; index < cards.size(); index++) {
                double x = (index % columns) * (columnWidth + GAP);
                double y = (index / columns) * (CARD_HEIGHT + GAP);
                cards.get(index).resizeRelocate(x, y, columnWidth, CARD_HEIGHT);
            }
        }

        private static int columns(double width) {
            return width < 0 || width >= WIDE_WIDTH ? 3 : 2;
        }
    }
}
