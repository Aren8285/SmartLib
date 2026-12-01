package com.smartlib;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartlib.config.AppProperties;
import com.smartlib.dto.BridgeDtos;
import com.smartlib.model.Book;
import com.smartlib.service.OpenLibraryClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class OpenLibraryClientTest {

    private final List<HttpServer> servers = new ArrayList<>();

    @AfterEach
    void stopServers() {
        servers.forEach(server -> server.stop(0));
    }

    private HttpServer server(int status, String body, long delayMs, AtomicInteger calls)
            throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search.json", exchange -> {
            if (calls != null) calls.incrementAndGet();
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            try {
                exchange.sendResponseHeaders(status, bytes.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            } catch (IOException ignored) {
                // The timeout test intentionally closes the socket early.
            }
        });
        server.start();
        servers.add(server);
        return server;
    }

    private OpenLibraryClient client(HttpServer server, boolean enabled, int timeoutMs) {
        AppProperties app = new AppProperties();
        app.getBridge().setOpenlibraryBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        app.getBridge().setOpenlibraryEnabled(enabled);
        app.getBridge().setOpenlibraryTimeoutMs(timeoutMs);
        return new OpenLibraryClient(app, new ObjectMapper());
    }

    private Book book() {
        return Book.builder().id("book1").title("Clean Code")
                .author("Robert C. Martin").isbn("9780132350884").build();
    }

    @Test
    void mapsReadableResultsAndMarksIsbnMatchesHighConfidence() throws Exception {
        String body = """
                {"docs":[{"key":"/works/OL1W","title":"Clean Code","author_name":["Robert C. Martin"],
                "ebook_access":"public","has_fulltext":true}]}
                """;
        HttpServer server = server(200, body, 0, null);
        BridgeDtos.SuggestResponse response = client(server, true, 2000).suggest(book());

        assertThat(response.getSuggestions()).hasSize(1);
        assertThat(response.getSuggestions().get(0).getTitle()).isEqualTo("Clean Code");
        assertThat(response.getSuggestions().get(0).getConfidence()).isEqualTo("HIGH");
        assertThat(response.getSuggestions().get(0).getUrl())
                .isEqualTo("http://127.0.0.1:" + server.getAddress().getPort() + "/works/OL1W");
    }

    @Test
    void cachesPerBookForTwentyFourHours() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = server(200, """
                {"docs":[{"key":"/works/OL1W","title":"Clean Code","author_name":["Robert C. Martin"],
                "ebook_access":"public"}]}
                """, 0, calls);
        OpenLibraryClient client = client(server, true, 2000);

        client.suggest(book());
        client.suggest(book());

        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void timeoutReturnsFriendlyEmptyResult() throws Exception {
        HttpServer server = server(200, """
                {"docs":[{"key":"/works/OL1W","title":"Clean Code","ebook_access":"public"}]}
                """, 600, null);
        BridgeDtos.SuggestResponse response = client(server, true, 100).suggest(book());

        assertThat(response.getSuggestions()).isEmpty();
        assertThat(response.getMessage()).isEqualTo("Suggestions are unavailable right now.");
    }

    @Test
    void httpErrorReturnsFriendlyEmptyResult() throws Exception {
        HttpServer server = server(500, "upstream error", 0, null);
        BridgeDtos.SuggestResponse response = client(server, true, 2000).suggest(book());

        assertThat(response.getSuggestions()).isEmpty();
        assertThat(response.getMessage()).isEqualTo("Suggestions are unavailable right now.");
    }

    @Test
    void malformedJsonReturnsFriendlyEmptyResult() throws Exception {
        HttpServer server = server(200, "{not-json", 0, null);
        BridgeDtos.SuggestResponse response = client(server, true, 2000).suggest(book());

        assertThat(response.getSuggestions()).isEmpty();
        assertThat(response.getMessage()).isEqualTo("Suggestions are unavailable right now.");
    }

    @Test
    void disabledHelperNeverCallsTheNetwork() {
        AppProperties app = new AppProperties();
        app.getBridge().setOpenlibraryEnabled(false);
        OpenLibraryClient client = new OpenLibraryClient(app, new ObjectMapper());

        BridgeDtos.SuggestResponse response = client.suggest(book());

        assertThat(response.getSuggestions()).isEmpty();
        assertThat(response.getMessage()).contains("disabled");
    }
}
