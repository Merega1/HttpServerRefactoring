package httpserver.ui;

import javafx.animation.AnimationTimer;
import javafx.scene.CacheHint;
import javafx.css.PseudoClass;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;

/** Owns the themed title bar and its window interactions. */
final class WorkbenchWindow {
    private static final double RESIZE_MARGIN = 6;
    private static final long DRAG_FRAME_INTERVAL = 33_000_000;
    private static final double MIN_WIDTH = 720;
    private static final double MIN_HEIGHT = 500;
    private static final PseudoClass MAXIMIZED = PseudoClass.getPseudoClass("maximized");
    private static final Edge[][] EDGES = {
            {Edge.NORTH_WEST, Edge.NORTH, Edge.NORTH_EAST},
            {Edge.WEST, Edge.CENTER, Edge.EAST},
            {Edge.SOUTH_WEST, Edge.SOUTH, Edge.SOUTH_EAST}
    };

    private final Stage stage;
    private final BorderPane frame;
    private final Scene scene;
    private final Button maximize;
    private final AnimationTimer dragTimer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            if (now - lastDragFrame >= DRAG_FRAME_INTERVAL) {
                applyPendingBounds();
                lastDragFrame = now;
            }
        }
    };
    private Rectangle2D restoredBounds;
    private Drag gesture;
    private Rectangle2D pendingBounds;
    private long lastDragFrame;

    WorkbenchWindow(Stage stage, WorkbenchView content, String stylesheet) {
        this.stage = stage;
        stage.initStyle(StageStyle.UNDECORATED);
        stage.setTitle("HTTP Workbench");
        frame = new BorderPane(content);
        frame.getStyleClass().addAll("workbench", "workbench-window");
        scene = new Scene(frame);
        scene.getStylesheets().add(stylesheet);
        stage.setScene(scene);

        maximize = windowButton("maximize-window", "\u25a1", "Maximize", this::toggleMaximized);
        maximize.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.SECONDARY) {
                toggleMaximized();
            }
        });
        frame.setTop(titleBar());
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F11), this::toggleMaximized);
        installResizeHandlers();
    }

    void show() {
        var area = Screen.getPrimary().getVisualBounds();
        double width = area.getWidth() * 0.8;
        double height = area.getHeight() * 0.85;
        setBounds(new Rectangle2D(area.getMinX() + (area.getWidth() - width) / 2,
                area.getMinY() + (area.getHeight() - height) / 2, width, height));
        stage.show();
    }

    private HBox titleBar() {
        var grip = new HBox(ViewComponents.label(stage.getTitle(), "window-title"));
        grip.setId("window-title-grip");
        grip.getStyleClass().add("window-title-grip");
        HBox.setHgrow(grip, Priority.ALWAYS);
        grip.setOnMousePressed(event -> {
            if (restoredBounds == null && event.getButton() == MouseButton.PRIMARY) {
                beginDrag(Edge.CENTER, event);
            }
        });
        grip.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2
                    && event.isStillSincePress()) {
                toggleMaximized();
            }
        });

        var minimize = windowButton("minimize-window", "\u2212", "Minimize", () -> stage.setIconified(true));
        var close = windowButton("close-window", "\u00d7", "Close",
                () -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)));
        var bar = new HBox(grip, minimize, maximize, close);
        bar.getStyleClass().add("window-title-bar");
        return bar;
    }

    private static Button windowButton(String id, String glyph, String label, Runnable action) {
        var button = new Button();
        button.setId(id);
        button.getStyleClass().add("window-control");
        button.setOnAction(event -> action.run());
        describeButton(button, glyph, label);
        return button;
    }

    private static void describeButton(Button button, String glyph, String label) {
        button.setText(glyph);
        button.setAccessibleText(label);
        button.setTooltip(new Tooltip(label));
    }

    /** Fills the current monitor's work area and remembers the previous window bounds. */
    private void toggleMaximized() {
        finishDrag();
        var area = screenFor(bounds()).getVisualBounds();
        if (restoredBounds == null) {
            restoredBounds = bounds();
            setBounds(area);
            describeButton(maximize, "\u2750", "Restore");
        } else {
            setBounds(fitInside(restoredBounds, area));
            restoredBounds = null;
            describeButton(maximize, "\u25a1", "Maximize");
        }
        frame.pseudoClassStateChanged(MAXIMIZED, restoredBounds != null);
    }

    private void installResizeHandlers() {
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            if (gesture == null) {
                scene.setCursor(edgeAt(event).cursor);
            }
        });
        frame.setOnMouseExited(event -> {
            if (gesture == null) {
                scene.setCursor(Cursor.DEFAULT);
            }
        });
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            var edge = edgeAt(event);
            if (edge != Edge.CENTER && event.getButton() == MouseButton.PRIMARY) {
                beginDrag(edge, event);
                event.consume();
            }
        });
        scene.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> {
            if (gesture != null) {
                queueBounds(event);
                event.consume();
            }
        });
        scene.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
            if (gesture != null && event.getButton() == MouseButton.PRIMARY) {
                if (!event.isStillSincePress()) {
                    queueBounds(event);
                }
                finishDrag();
            }
        });
        stage.focusedProperty().addListener((property, wasFocused, focused) -> {
            if (!focused) {
                finishDrag();
            }
        });
    }

    private Edge edgeAt(MouseEvent event) {
        if (restoredBounds != null) {
            return Edge.CENTER;
        }
        int row = edgeIndex(event.getSceneY(), scene.getHeight());
        int column = edgeIndex(event.getSceneX(), scene.getWidth());
        return EDGES[row][column];
    }

    private static int edgeIndex(double position, double size) {
        if (position < RESIZE_MARGIN) {
            return 0;
        }
        return position >= size - RESIZE_MARGIN ? 2 : 1;
    }

    private void beginDrag(Edge edge, MouseEvent event) {
        var initial = bounds();
        var area = screenFor(initial).getVisualBounds();
        var minWidth = Math.min(MIN_WIDTH, area.getWidth());
        var minHeight = Math.min(MIN_HEIGHT, area.getHeight());
        gesture = new Drag(edge, event.getScreenX(), event.getScreenY(), initial, minWidth, minHeight);
        if (edge == Edge.CENTER) {
            frame.setCache(true);
            frame.setCacheHint(CacheHint.SPEED);
        }
        scene.setCursor(edge.cursor);
        lastDragFrame = 0;
        dragTimer.start();
    }

    private void queueBounds(MouseEvent event) {
        pendingBounds = gesture.boundsAt(event.getScreenX(), event.getScreenY());
    }

    /** Applies the latest pointer position once per pulse during a drag. */
    private void applyPendingBounds() {
        if (pendingBounds != null) {
            setBounds(pendingBounds);
            pendingBounds = null;
        }
    }

    private void finishDrag() {
        dragTimer.stop();
        applyPendingBounds();
        gesture = null;
        frame.setCache(false);
        scene.setCursor(Cursor.DEFAULT);
    }

    private Rectangle2D bounds() {
        return new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
    }

    private void setBounds(Rectangle2D bounds) {
        if (stage.getX() != bounds.getMinX()) {
            stage.setX(bounds.getMinX());
        }
        if (stage.getY() != bounds.getMinY()) {
            stage.setY(bounds.getMinY());
        }
        if (stage.getWidth() != bounds.getWidth()) {
            stage.setWidth(bounds.getWidth());
        }
        if (stage.getHeight() != bounds.getHeight()) {
            stage.setHeight(bounds.getHeight());
        }
    }

    private static Screen screenFor(Rectangle2D bounds) {
        double x = bounds.getMinX() + bounds.getWidth() / 2;
        double y = bounds.getMinY() + bounds.getHeight() / 2;
        return Screen.getScreensForRectangle(x, y, 1, 1).stream().findFirst().orElseGet(Screen::getPrimary);
    }

    private static Rectangle2D fitInside(Rectangle2D bounds, Rectangle2D area) {
        double width = Math.min(bounds.getWidth(), area.getWidth());
        double height = Math.min(bounds.getHeight(), area.getHeight());
        double x = Math.max(area.getMinX(), Math.min(bounds.getMinX(), area.getMaxX() - width));
        double y = Math.max(area.getMinY(), Math.min(bounds.getMinY(), area.getMaxY() - height));
        return new Rectangle2D(x, y, width, height);
    }

    private enum Edge {
        NORTH_WEST(-1, -1, Cursor.NW_RESIZE), NORTH(0, -1, Cursor.N_RESIZE), NORTH_EAST(1, -1, Cursor.NE_RESIZE),
        WEST(-1, 0, Cursor.W_RESIZE), CENTER(0, 0, Cursor.DEFAULT), EAST(1, 0, Cursor.E_RESIZE),
        SOUTH_WEST(-1, 1, Cursor.SW_RESIZE), SOUTH(0, 1, Cursor.S_RESIZE), SOUTH_EAST(1, 1, Cursor.SE_RESIZE);

        private final int horizontal;
        private final int vertical;
        private final Cursor cursor;

        Edge(int horizontal, int vertical, Cursor cursor) {
            this.horizontal = horizontal;
            this.vertical = vertical;
            this.cursor = cursor;
        }
    }

    private record Drag(Edge edge, double startX, double startY, Rectangle2D initial,
                        double minWidth, double minHeight) {
        Rectangle2D boundsAt(double screenX, double screenY) {
            double dx = screenX - startX;
            double dy = screenY - startY;
            if (edge == Edge.CENTER) {
                return new Rectangle2D(initial.getMinX() + dx, initial.getMinY() + dy,
                        initial.getWidth(), initial.getHeight());
            }
            double width = edge.horizontal == 0 ? initial.getWidth()
                    : Math.max(minWidth, initial.getWidth() + dx * edge.horizontal);
            double height = edge.vertical == 0 ? initial.getHeight()
                    : Math.max(minHeight, initial.getHeight() + dy * edge.vertical);
            double x = edge.horizontal < 0 ? initial.getMaxX() - width : initial.getMinX();
            double y = edge.vertical < 0 ? initial.getMaxY() - height : initial.getMinY();
            return new Rectangle2D(x, y, width, height);
        }
    }
}
