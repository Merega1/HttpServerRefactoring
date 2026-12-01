# HTTP package UML

The diagrams cover `httpserver.http`. Each class labeled `builder` represents the nested `Builder` of the class it builds.

## Messages and builders

```mermaid
classDiagram
    direction TB
    class HttpRequestBuilder {
        <<builder>>
        +header(name, value) Builder
        +text(text) Builder
        +body(bytes) Builder
        +build() HttpRequest
    }
    class HttpResponseBuilder {
        <<builder>>
        +header(name, value) Builder
        +text(text) Builder
        +body(bytes) Builder
        +build() HttpResponse
    }
    class HttpHeadersBuilder {
        <<builder>>
        +add(name, value) Builder
        +build() HttpHeaders
    }
    class HttpRequest {
        <<record>>
        +method() HttpMethod
        +target() String
        +version() String
    }
    class HttpResponse {
        <<record>>
        +status() HttpStatus
    }
    class HttpMethod {
        <<enumeration>>
        GET
        POST
        UPDATE
    }
    class HttpStatus {
        <<enumeration>>
        +code() int
        +reasonPhrase() String
    }
    class HttpHeaders {
        +values(name) List
        +firstValue(name) Optional
    }
    class HttpBody {
        +length() int
        +bytes() byteArray
        +asText(charset) String
    }

    HttpRequestBuilder ..> HttpRequest : builds
    HttpResponseBuilder ..> HttpResponse : builds
    HttpRequestBuilder --> HttpHeadersBuilder
    HttpResponseBuilder --> HttpHeadersBuilder
    HttpHeadersBuilder ..> HttpHeaders : builds
    HttpRequest --> HttpMethod
    HttpResponse --> HttpStatus
    HttpRequest --> HttpHeaders
    HttpResponse --> HttpHeaders
    HttpRequest --> HttpBody
    HttpResponse --> HttpBody
```

## Parsing and writing

```mermaid
classDiagram
    direction TB
    class HttpRequestParser {
        +parse(InputStream) Optional~HttpRequest~
    }
    class HttpParseException {
        +status() HttpStatus
    }
    class HttpResponseWriter {
        +write(HttpResponse, OutputStream) void
        +write(HttpResponse, OutputStream, closeConnection) void
    }
    class HttpRequest {
        <<record>>
    }
    class HttpResponse {
        <<record>>
    }

    HttpRequestParser ..> HttpRequest : creates
    HttpRequestParser ..> HttpParseException : throws
    HttpResponseWriter ..> HttpResponse : encodes
```

`ClientHandler` supplies the socket streams. `Router` extracts path parameters from the parsed request target and passes them to the selected handler.
