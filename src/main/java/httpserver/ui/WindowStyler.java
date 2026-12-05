package httpserver.ui;

import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinNT.OSVERSIONINFOEX;
import com.sun.jna.platform.win32.WinReg;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Isolates optional Windows 11 theme, accent, and native caption integration. */
final class WindowStyler {
    private static final System.Logger LOGGER = System.getLogger(WindowStyler.class.getName());
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    private static final int DWMWA_CAPTION_COLOR = 35;
    private static final int DWMWA_TEXT_COLOR = 36;
    private static final int DWMWA_SYSTEMBACKDROP_TYPE = 38;
    private static final int DWMSBT_MAINWINDOW = 2;
    private static final String PERSONALIZE = "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize";

    private final Stage stage;
    private final Region root;
    private boolean refreshing;

    WindowStyler(Stage stage, Region root) {
        this.stage = stage;
        this.root = root;
    }

    /** Registers the installed variable font once, from Application.init(), before CSS resolves fonts. */
    static void loadSystemFont() {
        if (!Platform.isWindows()) return;
        try {
            if (windows11Build() == 0) return;
            String windows = System.getenv("WINDIR");
            if (windows != null && Font.loadFont(Path.of(windows, "Fonts", "SegUIVar.ttf")
                    .toUri().toString(), 14) == null) {
                LOGGER.log(System.Logger.Level.WARNING, "Could not register the installed Segoe UI Variable font");
            }
        } catch (LinkageError | RuntimeException error) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not load the Windows UI font", error);
        }
    }

    /** Styles the HWND only after it exists; refreshes system preferences when focus returns. */
    void install() {
        stage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> refresh());
        stage.focusedProperty().addListener((property, previous, focused) -> {
            if (focused && stage.isShowing()) refresh();
        });
    }

    /** Registry reads and native library loading happen off the FX Application Thread. */
    private void refresh() {
        if (refreshing) return;
        refreshing = true;
        CompletableFuture.supplyAsync(WindowStyler::readPreferences).whenComplete((preferences, error) ->
                javafx.application.Platform.runLater(() -> {
                    refreshing = false;
                    if (!stage.isShowing()) return;
                    if (error != null) {
                        LOGGER.log(System.Logger.Level.WARNING, "Could not read the Windows theme", error);
                        return;
                    }
                    apply(preferences);
                }));
    }

    private static Preferences readPreferences() {
        String requested = System.getProperty("workbench.theme", "system").toLowerCase(Locale.ROOT);
        boolean dark = requested.equals("dark");
        int build = 0;
        Integer accent = null;
        if (Platform.isWindows()) {
            try {
                build = windows11Build();
                if (build != 0) {
                    if (requested.equals("system")) {
                        try {
                            dark = Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER,
                                    PERSONALIZE, "AppsUseLightTheme") == 0;
                        } catch (RuntimeException error) {
                            LOGGER.log(System.Logger.Level.DEBUG, "Windows theme preference unavailable", error);
                        }
                    }
                    var color = new IntByReference();
                    if (WindowsNative.DWM.DwmGetColorizationColor(color, new IntByReference()) >= 0) {
                        accent = color.getValue() & 0x00ffffff; // DWM returns ARGB, not COLORREF.
                    }
                }
            } catch (LinkageError | RuntimeException error) {
                LOGGER.log(System.Logger.Level.WARNING, "Native window styling is unavailable", error);
            }
        }
        return new Preferences(build, dark, accent);
    }

    private static int windows11Build() {
        var version = new OSVERSIONINFOEX();
        return VersionNative.API.RtlGetVersion(version) == 0
                && version.dwMajorVersion.intValue() == 10 && version.wProductType == 1
                && version.dwBuildNumber.intValue() >= 22000 ? version.dwBuildNumber.intValue() : 0;
    }

    /** Keeps all style rules in CSS; only the two runtime accent tokens are supplied here. */
    private void apply(Preferences preferences) {
        String theme = preferences.dark() ? "theme-dark" : "theme-light";
        if (!root.getStyleClass().contains(theme)) {
            root.getStyleClass().removeAll("theme-light", "theme-dark");
            root.getStyleClass().add(theme);
        }
        String tokens = "";
        if (preferences.accentRgb() != null) {
            int rgb = preferences.accentRgb();
            Color accent = Color.rgb((rgb >>> 16) & 255, (rgb >>> 8) & 255, rgb & 255);
            double luminance = 0.2126 * linear(accent.getRed())
                    + 0.7152 * linear(accent.getGreen()) + 0.0722 * linear(accent.getBlue());
            tokens = String.format(Locale.ROOT, "-wb-accent: #%06x; -wb-on-accent: %s;",
                    rgb, luminance > 0.179 ? "black" : "white");
        }
        if (!root.getStyle().equals(tokens)) root.setStyle(tokens);
        root.applyCss();
        if (preferences.build() < 22000) return; // No DWM/User32 calls on other operating systems.
        try {
            HWND window = findWindow();
            if (window == null) {
                LOGGER.log(System.Logger.Level.WARNING, "Could not locate the JavaFX window HWND");
                return;
            }
            setAttribute(window, DWMWA_USE_IMMERSIVE_DARK_MODE, preferences.dark() ? 1 : 0);
            if (root.getBackground() != null && !root.getBackground().getFills().isEmpty()
                    && root.getBackground().getFills().get(0).getFill() instanceof Color background) {
                setAttribute(window, DWMWA_CAPTION_COLOR, colorRef(background));
            }
            setAttribute(window, DWMWA_TEXT_COLOR,
                    colorRef(preferences.dark() ? Color.WHITE : Color.BLACK));
            if (preferences.build() >= 22621) {
                setAttribute(window, DWMWA_SYSTEMBACKDROP_TYPE, DWMSBT_MAINWINDOW);
            }
        } catch (LinkageError | RuntimeException error) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not style the native caption", error);
        }
    }

    /** Uses public Win32 APIs and the process/title pair, without JavaFX internal reflection. */
    private HWND findWindow() {
        HWND[] found = {null};
        String title = stage.getTitle();
        long process = ProcessHandle.current().pid();
        WindowsNative.USER.EnumWindows((window, data) -> {
            var owner = new IntByReference();
            WindowsNative.USER.GetWindowThreadProcessId(window, owner);
            if (Integer.toUnsignedLong(owner.getValue()) == process
                    && WindowsNative.USER.IsWindowVisible(window)
                    && WindowsNative.USER.GetWindowTextLength(window) == title.length()) {
                char[] text = new char[title.length() + 1];
                WindowsNative.USER.GetWindowText(window, text, text.length);
                if (title.equals(Native.toString(text))) {
                    found[0] = window;
                    return false;
                }
            }
            return true;
        }, null);
        return found[0];
    }

    private static void setAttribute(HWND window, int attribute, int value) {
        int result = WindowsNative.DWM.DwmSetWindowAttribute(window, attribute, new IntByReference(value), 4);
        if (result < 0) {
            LOGGER.log(System.Logger.Level.WARNING, "DWM attribute " + attribute
                    + " failed: 0x" + Integer.toHexString(result));
        }
    }

    private static int colorRef(Color color) {
        return (int) Math.round(color.getRed() * 255)
                | (int) Math.round(color.getGreen() * 255) << 8
                | (int) Math.round(color.getBlue() * 255) << 16;
    }

    private static double linear(double value) {
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private record Preferences(int build, boolean dark, Integer accentRgb) {}

    public interface VersionApi extends StdCallLibrary {
        int RtlGetVersion(OSVERSIONINFOEX version);
    }

    public interface DwmApi extends StdCallLibrary {
        int DwmSetWindowAttribute(HWND window, int attribute, IntByReference value, int size);
        int DwmGetColorizationColor(IntByReference color, IntByReference opaqueBlend);
    }

    private static final class VersionNative {
        private static final VersionApi API = Native.load("ntdll", VersionApi.class, W32APIOptions.DEFAULT_OPTIONS);
    }

    private static final class WindowsNative {
        private static final DwmApi DWM = Native.load("dwmapi", DwmApi.class);
        private static final User32 USER = User32.INSTANCE;
    }
}
