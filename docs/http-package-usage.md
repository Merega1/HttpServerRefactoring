# Using the HTTP package

Use `httpserver.http` in handlers, connection code, and tests. Both message types are immutable records.

## Read a request

Pass a byte stream to `HttpRequestParser`. Reuse the same buffered stream for subsequent requests on one connection, because buffering can read ahead.

```java
import httpserver.http.HttpParseException;
import httpserver.http.HttpRequestParser;

var parser = new HttpRequestParser();
try {
    var parsed = parser.parse(input);
    if (parsed.isPresent()) {
        var request = parsed.orElseThrow();
        System.out.println(request.method() + " " + request.target());
        request.headers().firstValue("Accept").ifPresent(System.out::println);
    }
} catch (HttpParseException error) {
    // The connection handler sends error.status() and closes the connection.
}
```

An empty result marks a clean end of the stream. `HttpParseException.status()` identifies a request error. The parser supports HTTP/1.1 origin-form targets with `GET`, `POST`, and the project's `UPDATE` method. Send one `Host` field. For a request body, send a single byte-based `Content-Length`. The parser returns an error for unsupported transfer coding or expectations.

The default body limit is 16 MiB. Use `new HttpRequestParser(maxBodyBytes)` to choose a different limit. Each request or header line has an 8 KiB limit, and the header section has a 64 KiB limit.

## Build a request in a test

```java
import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;

var request = HttpRequest.builder(HttpMethod.UPDATE, "/update/demo.txt", "HTTP/1.1")
        .header("Content-Type", "text/plain; charset=UTF-8")
        .text("Hello")
        .build();
```

Use `body().asText(charset)` to decode text or `body().bytes()` to retrieve a copy of the raw bytes. `headers().values(name)` returns all stored values. Header lookups are case-insensitive.

## Build and write a response

```java
import httpserver.http.HttpResponse;
import httpserver.http.HttpResponseWriter;
import httpserver.http.HttpStatus;

var response = HttpResponse.builder(HttpStatus.OK)
        .header("Content-Type", "text/plain; charset=UTF-8")
        .text("Hello")
        .build();

new HttpResponseWriter().write(response, output);
```

Use `.body(fileBytes)` for binary data. The writer computes `Content-Length` from the bytes and flushes the output. Pass `true` as the third argument when the connection handler will close the socket. For `304 Not Modified`, build a response with headers and an empty body.

## Get a route parameter

`request.target()` returns the full incoming target. `Main` registers templates such as `GET /file/{filename}`, and the router passes the captured filename to the handler separately. For `/file/demo.txt?download=1`, the target remains intact and the route parameter is `demo.txt`.

[Package UML](http-package-uml.md) · [Refactoring report](http-package-refactoring.md)
