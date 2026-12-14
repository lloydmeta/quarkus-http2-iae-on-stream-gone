package com.beachape;

import java.util.Collection;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.LogRecord;

/**
 * Detects records logged at ERROR (JUL {@link Level#SEVERE}) or above, whatever the attached
 * throwable. The exception that a cancelled HTTP/2 stream surfaces as depends on the Vert.x and
 * Netty versions (Netty's {@code IllegalArgumentException: Stream no longer exists} on Quarkus 3,
 * Vert.x's {@code HttpClosedException} on Quarkus 4), so matching on the type would let the
 * monitored behaviour pass silently whenever that type changes.
 */
final class ErrorLevelRecords {

    private ErrorLevelRecords() {}

    static Optional<LogRecord> firstAtErrorOrAbove(Collection<LogRecord> records) {
        return records.stream()
                .filter(record -> record.getLevel().intValue() >= Level.SEVERE.intValue())
                .findFirst();
    }
}
