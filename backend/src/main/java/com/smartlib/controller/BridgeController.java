package com.smartlib.controller;

import com.smartlib.dto.BridgeDtos;
import com.smartlib.dto.PageResponse;
import com.smartlib.exception.ResourceNotFoundException;
import com.smartlib.model.Book;
import com.smartlib.model.ResourceType;
import com.smartlib.repository.BookRepository;
import com.smartlib.service.DigitalResourceService;
import com.smartlib.service.OpenLibraryClient;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/bridge")
@RequiredArgsConstructor
public class BridgeController {

    private final DigitalResourceService resourceService;
    private final OpenLibraryClient openLibraryClient;
    private final BookRepository bookRepository;

    // ─────────── librarian ───────────

    @PostMapping("/resources")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('LIBRARIAN')")
    public BridgeDtos.ResourceResponse create(Authentication authentication,
                                              @RequestBody BridgeDtos.ResourceRequest request) {
        return resourceService.create(authentication.getName(), request);
    }

    @PutMapping("/resources/{id}")
    @PreAuthorize("hasRole('LIBRARIAN')")
    public BridgeDtos.ResourceResponse update(@PathVariable String id,
                                              @RequestBody BridgeDtos.ResourceRequest request) {
        return resourceService.update(id, request);
    }

    @DeleteMapping("/resources/{id}")
    @PreAuthorize("hasRole('LIBRARIAN')")
    public Map<String, Object> delete(@PathVariable String id) {
        resourceService.softDelete(id);
        return Map.of("deleted", true);
    }

    @GetMapping("/resources")
    @PreAuthorize("hasRole('LIBRARIAN')")
    public PageResponse<BridgeDtos.ResourceResponse> list(
            @RequestParam(required = false) String bookId,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) ResourceType type,
            @RequestParam(defaultValue = "false") boolean includeInactive,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return resourceService.list(bookId, subject, type, includeInactive, page, size);
    }

    @GetMapping("/suggest")
    @PreAuthorize("hasRole('LIBRARIAN')")
    public BridgeDtos.SuggestResponse suggest(@RequestParam String bookId) {
        Book book = bookRepository.findById(bookId)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found: " + bookId));
        return openLibraryClient.suggest(book);
    }

    @GetMapping("/stats")
    @PreAuthorize("hasRole('LIBRARIAN')")
    public BridgeDtos.StatsResponse stats() {
        return resourceService.stats();
    }

    // ─────────── student ───────────

    @GetMapping("/for-book/{bookId}")
    @PreAuthorize("hasRole('STUDENT')")
    public BridgeDtos.ForBookResponse forBook(@PathVariable String bookId,
                                              Authentication authentication) {
        return resourceService.forBook(authentication.getName(), bookId);
    }

    @PostMapping("/resources/{id}/open")
    @PreAuthorize("hasRole('STUDENT')")
    public BridgeDtos.OpenedResourceResponse open(@PathVariable String id) {
        return resourceService.open(id);
    }

    @PostMapping("/resources/{id}/mark-read")
    @PreAuthorize("hasRole('STUDENT')")
    public BridgeDtos.MarkReadResponse markRead(@PathVariable String id,
                                                Authentication authentication) {
        return resourceService.markRead(authentication.getName(), id);
    }

    @GetMapping("/my-reads")
    @PreAuthorize("hasRole('STUDENT')")
    public List<BridgeDtos.MyReadResponse> myReads(Authentication authentication) {
        return resourceService.myReads(authentication.getName());
    }
}
