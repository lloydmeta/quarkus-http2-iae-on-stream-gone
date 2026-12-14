# quarkus-http2-iae-on-stream-gone

Minimal reproducer showing Quarkus' `QuarkusErrorHandler` logging a **benign HTTP/2 client stream reset at ERROR** on Quarkus 3.x. It is fixed in Quarkus 4 (see [Status on Quarkus 4](#status-on-quarkus-4)), and this repo now keeps the test as a regression guard.

When an HTTP/2 client cancels a stream while the server is still streaming a static resource, Netty throws `java.lang.IllegalArgumentException: Stream no longer exists: N`. That throwable reaches `QuarkusErrorHandler`, which only downgrades the log to DEBUG when the *top-level* failure is an `IOException`. An `IllegalArgumentException` is not, so a routine client disconnect is logged at ERROR and pollutes error-rate SLOs.

This is the HTTP/2 variant of [quarkus#33980](https://github.com/quarkusio/quarkus/issues/33980) where a client disconnect does try to log at DEBUG.

## Issue

A static resource served from `META-INF/resources` goes through Vert.x `StaticHandler` -> `HttpServerResponse.sendFile` -> `AsyncFile` -> `Pipe` -> `Http2ServerResponse.write`. The `AsyncFile` reads the file in 8 KiB chunks and pipes each chunk to the response as a separate DATA write.

The IAE only fires when Vert.x issues an outbound DATA write **after** the client's `RST_STREAM` has been processed (Netty has already removed the stream). So three conditions must all hold:

* HTTP/2: Over HTTP/1.1 a mid-write disconnect is an `IOException` (already DEBUG). There is no per-stream reset.
* Multiple DATA frames: A body that fits in a single `writeData` cannot race. The asset must exceed the 8 KiB `AsyncFile` read buffer; this repo generates a 4 MiB file at build time.
* A cancel mid-stream: The client reads the first byte (server is now streaming) then sends `RST_STREAM(CANCEL)` while keeping the connection open.

The default HTTP/2 flow-control window (~64 KiB) helps: the server sends the first window, parks, and its in-flight `AsyncFile` read completes *after* the reset arrives, calling `writeData` on the now-removed stream.

`QuarkusErrorHandler` (Quarkus 3.37.3) classifies the failure like this, with no recursive cause inspection, so anything whose top-level type is not `IOException` is ERROR-logged:

```java
if (exception instanceof IOException) {
    log.debugf(exception, "IOError processing HTTP request to %s failed, the client likely terminated the connection. Error id: %s",
        event.request().uri(), uuid);
} else {
    log.errorf(exception, "HTTP Request to %s failed, error id: %s", event.request().uri(), uuid);
}
```

## Running the tests

```bash
./gradlew clean test
```

The tests encode the *expected* behaviour (a benign client disconnect must not be ERROR-logged), so the HTTP/2 test **fails** on Quarkus 3.x and passes once the bug is fixed.

| Test | On Quarkus 3.37.3 | On Quarkus 4.0.2 | What it asserts |
|------|------------------|------------------|-----------------|
| `http2StreamReset_shouldNotBeLoggedAtError` | **FAIL** | PASS | Over cleartext HTTP/2, cancelling mid-stream must not make `QuarkusErrorHandler` log at ERROR. On 3.x it does: `IllegalArgumentException: Stream no longer exists` at ERROR |
| `http1StreamReset_isNotLoggedAtError` | PASS | PASS | Over HTTP/1.1 the same cancel does **not** produce that ERROR (it is a DEBUG `IOException`), which isolates the bug to HTTP/2 |

## Status on Quarkus 4

Reported upstream as [quarkus#55491](https://github.com/quarkusio/quarkus/issues/55491) and fixed by [quarkus#55492](https://github.com/quarkusio/quarkus/pull/55492) (milestone 4.0.0.Beta1, not backported to 3.40.x). On Quarkus 4 (Vert.x 5, Netty 4.2) the mid-stream HTTP/2 cancel reaches `QuarkusErrorHandler` as `io.vertx.core.http.HttpClosedException: Stream was closed`, which `QuarkusErrorHandler` now logs at DEBUG alongside `IOException`. The HTTP/2 test stays as a regression guard.

Because the exception type changed between Vert.x/Netty versions, the tests flag any `QuarkusErrorHandler` record at ERROR or above, whatever the throwable. Matching only `IllegalArgumentException: Stream no longer exists` would let the HTTP/2 test pass on Quarkus 4 even if `HttpClosedException` were logged at ERROR, because that exception is a `RuntimeException`, not an `IllegalArgumentException`. `ErrorLevelRecordsTest` checks the detector against both exception types.

A green run on Quarkus 4 only means something if the cancels actually reached `QuarkusErrorHandler`. Each test therefore raises that logger to DEBUG for its duration and fails unless the capture saw at least one record from it, so a renamed logger or a detached capture fails the test instead of passing silently.


## Requirements

* Java 25 (Quarkus 4 requires Java 21 or later)
* Quarkus 4.0.2 (the bug reproduces on 3.x up to at least 3.40.1; see `build.gradle.kts`)
* Gradle 9.6.1 (via the wrapper; Quarkus 4 requires Gradle 9.6 or later)
