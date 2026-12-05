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

import static httpserver.ui.ViewComponents.endpointLabel;
import static httpserver.ui.ViewComponents.horizontalSpacer;
import static httpserver.ui.ViewComponents.label;

/** Displays the server overview and keeps edits to the next-start settings. */
final class ServerView extends ScrollPane {
    ServerView(String endpoint) {
        setId("server-view");
        getStyleClass().add("page-scroll");
        setFitToWidth(true);
        setFitToHeight(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        var dashboard = dashboard();
        var page = new VBox(20, heading(endpoint), dashboard);
        page.getStyleClass().add("page");
        VBox.setVgrow(dashboard, Priority.ALWAYS);
        setContent(page);
    }

    private static HBox heading(String endpoint) {
        var stop = new Button("Stop");
        stop.setDisable(true);

        var header = new HBox(12, label("Server", "page-title"), label("Preview data", "preview-label"),
                horizontalSpacer(), label("Running", "status-chip"), endpointLabel(endpoint), stop);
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

    private static MetricCards metrics() {
        return new MetricCards(capacity("Busy workers", 8, 8),
                capacity("Queued connections", 3, 32),
                metric("Requests/sec", "3"), metric("Uptime", "06m 24s"));
    }

    private static VBox metric(String description, String value) {
        var title = label(description, "metric-label");
        title.setWrapText(true);
        var number = label(value, "metric-value");
        number.getStyleClass().add("protocol");
        var card = new VBox(7, title, number);
        card.getStyleClass().add("metric-card");
        return card;
    }

    private static VBox capacity(String description, int count, int limit) {
        var card = metric(description, count + " / " + limit);
        var gauge = new ProgressBar((double) count / limit);
        gauge.setAccessibleText(description + " " + count + " of " + limit);
        gauge.setMaxWidth(Double.MAX_VALUE);
        gauge.getStyleClass().add("capacity-gauge");
        card.getChildren().add(gauge);
        return card;
    }

    private static VBox trafficPanel() {
        var heading = new HBox(10, label("Request rate", "section-title"),
                horizontalSpacer(), label("Last 60 seconds", "muted"));
        heading.setAlignment(Pos.CENTER_LEFT);

        var time = new NumberAxis(-60, 0, 15);
        var rate = new NumberAxis(0, 8, 2);
        var chart = new AreaChart<Number, Number>(time, rate);
        chart.setId("request-rate-chart");
        chart.setAccessibleText("Sample requests per second over the last minute");
        chart.setMinWidth(0);
        chart.setMinHeight(230);
        chart.setPrefHeight(330);
        chart.setLegendVisible(false);
        chart.setAnimated(false);
        chart.setCreateSymbols(false);
        chart.setVerticalGridLinesVisible(false);

        int[] sample = {1, 2, 2, 4, 3, 2, 2, 3, 5, 4, 2, 3, 4, 3, 2, 4, 6, 4, 3, 2, 3};
        var points = new XYChart.Series<Number, Number>();
        for (int index = 0; index < sample.length; index++) {
            points.getData().add(new XYChart.Data<>(index * 3 - 60, sample[index]));
        }
        chart.getData().add(points);
        VBox.setVgrow(chart, Priority.ALWAYS);

        var panel = new VBox(12, heading, chart);
        panel.getStyleClass().add("section-card");
        return panel;
    }

    private VBox configuration() {
        var numbers = new GridPane();
        numbers.setHgap(12);
        numbers.setVgap(12);
        addNumber(numbers, 0, "Port", "port", "45321");
        addNumber(numbers, 1, "Max workers", "workers", "12");
        addNumber(numbers, 2, "Queue capacity", "queue-capacity", "32");
        addNumber(numbers, 3, "Requests/min per IP", "rate-limit", "20");

        var root = new TextField();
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
        var folder = new VBox(6, rootLabel, new HBox(8, root, browse));

        var save = new Button("Save for next start");
        save.getStyleClass().add("primary-button");
        save.setMaxWidth(Double.MAX_VALUE);
        save.setDisable(true);

        var configuration = new VBox(17, label("Configuration", "section-title"), numbers, folder, save);
        configuration.getStyleClass().addAll("section-card", "configuration-panel");
        return configuration;
    }

    private static void addNumber(GridPane grid, int row, String caption, String id, String value) {
        var field = new TextField(value);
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
    }

    /** Places configuration below the overview when the available width is narrow. */
    private static final class ResponsiveDashboard extends Pane {
        private static final double GAP = 18;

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
        private static final double GAP = 10;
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
            return width < 0 || width >= WIDE_WIDTH ? 4 : 2;
        }
    }
}
