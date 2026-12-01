package com.smartlib.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartlib.config.AppProperties;
import com.smartlib.dto.BridgeDtos;
import com.smartlib.model.Book;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Read-only lookup against Open Library's search API. It never saves anything:
 * a librarian still has to approve and create the resource through the normal
 * endpoint. Failures are deliberately converted into a friendly empty result.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OpenLibraryClient {

    private static final String USER_AGENT = "SmartLib/1.0 (university project)";
    private static final Duration CACHE_TTL = Duration.ofHours(24);

    private final AppProperties app;
    private final ObjectMapper objectMapper;

    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private volatile RestClient client;

    public BridgeDtos.SuggestResponse suggest(Book book) {
        if (!app.getBridge().isOpenlibraryEnabled()) {
            return response(List.of(), "Open Library suggestions are disabled.");
        }
        String cacheKey = book.getId() != null ? book.getId() : book.getIsbn() + "|" + book.getTitle();
        CacheEntry cached = cache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.response();
        }
        BridgeDtos.SuggestResponse result = load(book);
        cache.put(cacheKey, new CacheEntry(Instant.now().plus(CACHE_TTL), result));
        return result;
    }

    private BridgeDtos.SuggestResponse load(Book book) {
        try {
            String isbn = normalizeIsbn(book.getIsbn());
            if (isbn != null) {
                List<BridgeDtos.Suggestion> matches = query(
                        "/search.json?isbn=" + isbn, true);
                if (!matches.isEmpty()) {
                    return response(matches, matches.size() + " open-access match"
                            + (matches.size() == 1 ? "" : "es") + " found.");
                }
            }
            String title = book.getTitle() == null ? "" : book.getTitle();
            String author = book.getAuthor() == null ? "" : book.getAuthor();
            if (!StringUtils.hasText(title) && !StringUtils.hasText(author)) {
                return response(List.of(), "No open-access matches found.");
            }
            List<BridgeDtos.Suggestion> matches = query("/search.json?title="
                    + encode(title) + "&author=" + encode(author) + "&limit=5", false);
            return matches.isEmpty()
                    ? response(List.of(), "No open-access matches found.")
                    : response(matches, matches.size() + " open-access match"
                            + (matches.size() == 1 ? "" : "es") + " found.");
        } catch (RestClientException | IllegalArgumentException e) {
            log.info("Open Library suggestions unavailable for \"{}\": {}", book.getTitle(), e.getMessage());
            return response(List.of(), "Suggestions are unavailable right now.");
        } catch (Exception e) {
            log.info("Open Library response could not be read for \"{}\": {}", book.getTitle(), e.getMessage());
            return response(List.of(), "Suggestions are unavailable right now.");
        }
    }

    private List<BridgeDtos.Suggestion> query(String pathAndQuery, boolean isbnMatch) {
        String body = client().get().uri(pathAndQuery).retrieve().body(String.class);
        if (!StringUtils.hasText(body)) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode docs = root.path("docs");
            if (!docs.isArray()) {
                return List.of();
            }
            List<BridgeDtos.Suggestion> suggestions = new ArrayList<>();
            Set<String> urls = new LinkedHashSet<>();
            for (JsonNode doc : docs) {
                boolean publicEdition = "public".equalsIgnoreCase(doc.path("ebook_access").asText(""));
                boolean fulltext = doc.path("has_fulltext").asBoolean(false);
                if (!publicEdition && !fulltext) {
                    continue;
                }
                String key = doc.path("key").asText("");
                if (!StringUtils.hasText(key) && doc.path("edition_key").isArray()
                        && !doc.path("edition_key").isEmpty()) {
                    key = "/books/" + doc.path("edition_key").get(0).asText("");
                }
                if (!StringUtils.hasText(key)) {
                    continue;
                }
                String url = key.startsWith("http")
                        ? key
                        : app.getBridge().getOpenlibraryBaseUrl().replaceAll("/+$", "")
                            + (key.startsWith("/") ? key : "/" + key);
                if (!urls.add(url)) {
                    continue;
                }
                String title = doc.path("title").asText("");
                if (!StringUtils.hasText(title)) {
                    continue;
                }
                String author = "Unknown author";
                JsonNode authors = doc.path("author_name");
                if (authors.isArray() && !authors.isEmpty()) {
                    author = authors.get(0).asText("Unknown author");
                }
                BridgeDtos.Suggestion suggestion = new BridgeDtos.Suggestion();
                suggestion.setTitle(title);
                suggestion.setAuthor(author);
                suggestion.setUrl(url);
                suggestion.setConfidence(isbnMatch ? "HIGH" : "MEDIUM");
                suggestions.add(suggestion);
                if (suggestions.size() >= 5) {
                    break;
                }
            }
            return suggestions;
        } catch (Exception e) {
            throw new IllegalArgumentException("Malformed Open Library response", e);
        }
    }

    private RestClient client() {
        RestClient current = client;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (client == null) {
                SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
                int timeout = Math.max(250, app.getBridge().getOpenlibraryTimeoutMs());
                factory.setConnectTimeout(timeout);
                factory.setReadTimeout(timeout);
                client = RestClient.builder()
                        .baseUrl(app.getBridge().getOpenlibraryBaseUrl().replaceAll("/+$", ""))
                        .requestFactory(factory)
                        .defaultHeader("User-Agent", USER_AGENT)
                        .build();
            }
            return client;
        }
    }

    private String normalizeIsbn(String isbn) {
        if (!StringUtils.hasText(isbn)) {
            return null;
        }
        String cleaned = isbn.replaceAll("[\\s-]", "");
        return cleaned.isEmpty() ? null : cleaned;
    }

    private String encode(String value) {
        return java.net.URLEncoder.encode(value == null ? "" : value,
                java.nio.charset.StandardCharsets.UTF_8);
    }

    private BridgeDtos.SuggestResponse response(List<BridgeDtos.Suggestion> suggestions, String message) {
        BridgeDtos.SuggestResponse response = new BridgeDtos.SuggestResponse();
        response.setSuggestions(suggestions);
        response.setMessage(message);
        return response;
    }

    private record CacheEntry(Instant expiresAt, BridgeDtos.SuggestResponse response) {
    }
}
