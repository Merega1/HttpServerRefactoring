# HTTP package refactoring report

The refactor gives request and response data immutable representations and separates message parsing, routing, and response writing.

| Original code smell | Principle affected | Refactoring and result |
|---|---|---|
| `HttpRequest` could start with empty fields, and the constructor used by the parser left the version unset. `HttpResponse` started with status code `0` and relied on several setters. | Encapsulation and valid object state | Immutable records require their essential fields. The **Builder pattern** assembles optional fields and creates a complete snapshot. |
| Methods were strings. Status codes and reason phrases were assigned independently in several handlers. | Type safety and DRY | `HttpMethod` represents supported operations. `HttpStatus` defines each code and reason phrase in one place. |
| Header maps exposed mutable state, treated case variants as different names, and overwrote repeated fields. | Encapsulation and DRY | `HttpHeaders` validates names and values, handles case-insensitive lookup, and exposes immutable values. |
| The parser read `Content-Length` as a count of Java characters. The file response handler converted gzip and other binary data into strings. | Correct data representation | `HttpBody` stores bytes with defensive copies. The parser reads exactly the declared byte count. File, range, and gzip data reach the writer as bytes. |
| `ClientHandler.parseRequest()` interpreted HTTP and split paths according to the file routes. | Single Responsibility Principle | `HttpRequestParser` produces a request with its full target and version. `Router` matches the final path parameter separately. |
| `HttpResponse`, `Utilities`, and handlers shared responsibility for serialization and body length. Socket cleanup emitted an extra response. | Single Responsibility Principle and DRY | `HttpResponseWriter` owns status-line formatting, framing, and flushing. It writes a bodyless `304`. Connection cleanup closes the socket. |

## Verification

All 11 JUnit tests passed with the Java 17 compilation target. Coverage includes router isolation and path matching, immutable response data, UTF-8 framing for requests and responses, invalid input, exact binary output, a bodyless `304`, and an in-memory connection carrying two responses. The first response in the connection test is gzip-compressed and is decompressed and compared with the original file bytes.

The offline Maven run stopped at missing dependencies for the Maven resources plugin. The tests were compiled with `javac --release 17` and run directly with the cached JUnit launcher.

[Package UML](http-package-uml.md) · [Usage guide](http-package-usage.md)
