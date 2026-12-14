package com.beachape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.http.HttpClosedException;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.logging.LogRecord;
import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.Level;
import org.junit.jupiter.api.Test;

class ErrorLevelRecordsTest {

    @Test
    void quarkus3NettyStreamGoneAtError_isDetected() {
        var record = record(Level.ERROR, new IllegalArgumentException("Stream no longer exists: 3"));

        assertEquals(Optional.of(record), ErrorLevelRecords.firstAtErrorOrAbove(List.of(record)));
    }

    @Test
    void quarkus4HttpClosedAtError_isDetected() {
        var record = record(Level.ERROR, new HttpClosedException("Stream was closed"));

        assertEquals(Optional.of(record), ErrorLevelRecords.firstAtErrorOrAbove(List.of(record)));
    }

    @Test
    void clientDisconnectsAtDebug_areIgnored() {
        var records = List.of(
                record(Level.DEBUG, new HttpClosedException("Stream was closed")),
                record(Level.DEBUG, new IOException("Broken pipe")),
                record(Level.WARN, new IllegalArgumentException("Stream no longer exists: 3")));

        assertTrue(ErrorLevelRecords.firstAtErrorOrAbove(records).isEmpty());
    }

    @Test
    void firstErrorAmongDebugRecords_isDetected() {
        var error = record(Level.ERROR, new HttpClosedException("Stream was closed"));
        var records = List.of(record(Level.DEBUG, new IOException("Broken pipe")), error);

        assertEquals(Optional.of(error), ErrorLevelRecords.firstAtErrorOrAbove(records));
    }

    private static LogRecord record(java.util.logging.Level level, Throwable thrown) {
        var record = new ExtLogRecord(level, "HTTP Request to /large-asset.bin failed", ErrorLevelRecordsTest.class.getName());
        record.setThrown(thrown);
        return record;
    }
}
