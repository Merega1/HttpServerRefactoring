# HTTP Server and JavaFX Workbench

A Java 17 HTTP server with a Windows 11 JavaFX desktop interface. The workbench controls the server, displays live metrics and event logs, browses the serving folder, and sends HTTP requests from an integrated client.

The project includes immutable HTTP messages, explicit routing, per-IP rate limiting, file operations, gzip compression, byte-range responses, ETags, automated tests, and a GitHub Actions build and release workflow.

## Requirements

- Windows 11 x64 for the desktop application.
- Internet access on the first launch to download tools and Maven dependencies.
- For manual Maven commands: JDK 17 and Maven 3.9.x, with JAVA_HOME pointing to the JDK directory.

OpenJFX 21 and the other Java dependencies are declared in [pom.xml](pom.xml). A separate JavaFX SDK installation is not required.

## Run the application

### Windows launcher

Open PowerShell in the repository root and run:

~~~powershell
.\run-windows.cmd
~~~

The launcher finds an installed Windows JDK 17 or downloads one, prepares Maven 3.9.11 under the ignored `.tools/windows/` directory, and starts the desktop application. Downloaded tools and its Maven dependency cache stay in that directory. Its environment changes apply only to that launch.

Optional commands:

~~~powershell
# Select a theme.
.\run-windows.cmd -Theme light
.\run-windows.cmd -Theme dark

# Print JavaFX rendering diagnostics.
.\run-windows.cmd -Diagnostics

# Prepare tools without opening the application.
.\run-windows.cmd -PrepareOnly
~~~

Launch from Windows PowerShell or Command Prompt for the native Windows window. Running Linux Java from WSL uses a Linux/WSLg window and does not apply the Windows title-bar styling.

### With an existing JDK and Maven

Confirm Maven uses Java 17, then launch:

~~~powershell
java -version
mvn -version
mvn javafx:run
~~~

The older `mvn -Pjavafx-preview javafx:run` command launches the same application; the profile is retained for compatibility.

If Maven reports an invalid JAVA_HOME, set it to the JDK installation directory, without the trailing bin:

~~~powershell
$env:JAVA_HOME = "C:\path\to\jdk-17"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
mvn -version
~~~

For graphics diagnostics with an existing Maven installation:

~~~powershell
mvn "-Dprism.verbose=true" javafx:run
~~~

On Windows, the diagnostic output can identify the D3D renderer as `com.sun.prism.d3d.D3DPipeline`. Actual pipeline selection depends on the system.

## Use the workbench

1. Open **Server**, choose a serving folder, and review the port, worker count, queue capacity, and per-IP request limit.
2. Select **Save for next start**, then **Start**. Configuration changes apply to the next server run.
3. Use **Requests** to choose a method, path, headers, and body, then inspect the response.
4. Use **Logs** for event history and **Files** to browse the selected serving folder.
5. Select **Stop** before closing the server or starting another instance on the same port.

The dashboard reports busy workers, queue usage, request rate, total requests, rejected connections, and uptime.

### Default configuration

| Setting | Default |
| --- | --- |
| Port | 45321 |
| Maximum workers | 8 |
| Queue capacity | 32 |
| Requests per minute per IP | 20 |
| Serving folder | Application working directory |

Desktop settings and recent server events are stored under `%USERPROFILE%\.http-workbench\`, in `settings.properties` and `events.log`. The settings store can also use the Java system property `httpserver.workbench.home`.

The command-line entry point is `httpserver.Main`. It can be run from an IDE with the Maven runtime classpath and starts the server on port 45321 without the desktop interface.

## HTTP endpoints

These are the routes registered by `Main.createRouter`:

| Method | Path | Operation |
| --- | --- | --- |
| POST | /create/{filename} | Create an empty file |
| GET | /file/{filename} | Read a file |
| UPDATE | /update/{filename} | Append the request body to a file |

UPDATE is a custom method retained by this project. PUT, DELETE, and /ping are not registered routes. Route parameters capture a final path segment.

With the server running on its default port, these commands create, update, and retrieve a file:

~~~powershell
curl.exe -i -X POST http://127.0.0.1:45321/create/example.txt
curl.exe -i -X UPDATE --data "Hello from the HTTP client" http://127.0.0.1:45321/update/example.txt
curl.exe -i http://127.0.0.1:45321/file/example.txt
~~~

A GET can also request a byte range or negotiate gzip compression:

~~~powershell
curl.exe -i -H "Range: bytes=0-4" http://127.0.0.1:45321/file/example.txt
curl.exe -i --compressed http://127.0.0.1:45321/file/example.txt
~~~

ETags returned by the server can be sent in an If-None-Match header for conditional retrieval. Exceeding the per-IP request limit returns 429; a missing file or unmatched route returns 404.

## Build and test

Run the verification suite using the same Windows tools as the launcher:

~~~powershell
.\run-windows.cmd -Verify
~~~

With JDK 17 and Maven already configured:

~~~powershell
mvn clean verify
~~~

Tests are in `src/test/java`. Maven writes test reports under `target/surefire-reports/` and the packaged JAR under `target/`. The JAR is a build artifact, not a standalone Windows installer; use the launcher or Maven command above to start the desktop app.

## Project structure

~~~text
.github/workflows/
    ci-cd.yml                    Build, test, package, and publish releases
docs/
    report.pdf                   Main refactoring report, including CI/CD
    package-sequences.pdf        Detailed package sequence diagrams
src/main/java/httpserver/
    Main.java                    Command-line entry point and shared routes
    Utilities.java               Retained utility methods
    http/                        Immutable messages, headers, parsing, writing
    routing/                     Route registration, matching, handler contracts
    server/                      Connections, workers, lifecycle, rate limiting
    files/                       File handlers, ETags, and range reads
    compression/                 Gzip compression services
    logging/                     Exchange values, JSON formatting, log sinks
    ui/                          JavaFX views, controller, settings, HTTP client
src/main/resources/httpserver/ui/
    workbench.css                Application styling
    fonts/                       Bundled fonts and their licenses
src/test/java/httpserver/        Protocol, routing, server, and service tests
pom.xml                         Maven dependencies and build configuration
run-windows.cmd                 Windows command-line launcher
run-windows.ps1                 Tool preparation, launch, and verification
~~~

The server has no JavaFX dependency. Request parsing and response writing are separate from routing and admission policy. File handlers use injected range, ETag, and compression services; the desktop controller performs network work on background executors.

## CI/CD

[The GitHub Actions workflow](.github/workflows/ci-cd.yml) runs for pushes and pull requests targeting main or master. It uses Ubuntu and Temurin JDK 17, executes `mvn -B verify`, verifies the packaged JAR, and uploads it as an artifact. On failure it attempts to upload test reports.

After a successful branch push, a dependent job publishes a GitHub Release with the JAR attached. Pull requests do not publish releases. This distributes build artifacts; it does not deploy a running service or validate interactive Windows behavior.

## Reports and diagrams

- [Refactoring report](docs/report.pdf)
- [Package sequence diagrams](docs/package-sequences.pdf)

The report covers the original and refactored architecture, implemented design patterns, code smells, testing, and CI/CD. The second PDF contains detailed package sequence diagrams.

## License

See [LICENSE](LICENSE). Bundled font licenses are kept alongside the font files.

