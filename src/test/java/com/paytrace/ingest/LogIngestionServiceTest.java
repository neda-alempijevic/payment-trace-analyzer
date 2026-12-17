package com.paytrace.ingest;

import com.paytrace.domain.Component;
import com.paytrace.domain.Direction;
import com.paytrace.domain.LogEvent;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class LogIngestionServiceTest {

    private static final String KEY_VALUE = "2026-12-18T09:14:03.120Z level=INFO comp=ATM_GATEWAY event=SEND "
            + "mti=0200 tid=ATM00417 stan=000123 tdt=1218091403 rrn=635209000123 "
            + "pan=476173******0010 amount=500000 cur=941";

    private static final String PIPE = "2026-12-18 09:14:03.150|PAYMENT_HOST|RECV|0200|"
            + "ATM00417|000123|1218091403|635209000123||500000";

    private final LogIngestionService service = new LogIngestionService(List.of(
            new KeyValueLineParser(),
            new PipeLineParser()
    ));

    @Test
    void mixedFileSkipsCommentsAndContinuesAfterABadLine() {
        List<String> lines = List.of(
                "# simulated extract",
                "",
                KEY_VALUE,
                "not a log line",
                PIPE
        );

        ParseResult result = service.ingest("mixed.log", lines);

        assertEquals(2, result.events().size());
        assertEquals(1, result.errors().size());

        LogEvent first = result.events().get(0);
        LogEvent second = result.events().get(1);
        assertEquals(3, first.lineNumber());
        assertEquals(Component.ATM_GATEWAY, first.component());
        assertEquals(Direction.SEND, first.direction());
        assertEquals(5, second.lineNumber());
        assertEquals(Component.PAYMENT_HOST, second.component());
        assertEquals(Direction.RECV, second.direction());

        ParseError error = result.errors().get(0);
        assertEquals("mixed.log", error.sourceFile());
        assertEquals(4, error.lineNo());
        assertEquals("not a log line", error.rawLine());
        assertFalse(error.reason().isBlank());
    }

    @Test
    void ingestReadsAFile() throws IOException {
        Path dir = Files.createTempDirectory("paytrace-ingest");
        try {
            Path file = dir.resolve("host.log");
            Files.writeString(file, "# comment\n\n" + PIPE + "\n");

            ParseResult result = service.ingest(file);

            assertEquals(1, result.events().size());
            assertEquals(0, result.errors().size());
            assertEquals("host.log", result.events().get(0).sourceFile());
            assertEquals(3, result.events().get(0).lineNumber());
        } finally {
            Files.deleteIfExists(dir.resolve("host.log"));
            Files.deleteIfExists(dir);
        }
    }
}
