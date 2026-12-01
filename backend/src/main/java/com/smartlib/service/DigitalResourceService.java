package com.smartlib.service;

import com.smartlib.config.AppProperties;
import com.smartlib.dto.BridgeDtos;
import com.smartlib.dto.PageResponse;
import com.smartlib.model.Book;
import com.smartlib.model.CopyStatus;
import com.smartlib.model.DigitalResource;
import com.smartlib.model.Loan;
import com.smartlib.model.LoanStatus;
import com.smartlib.model.ResourceRead;
import com.smartlib.model.ResourceScope;
import com.smartlib.model.ResourceType;
import com.smartlib.model.User;
import com.smartlib.model.WaitlistEntry;
import com.smartlib.model.WaitlistStatus;
import com.smartlib.repository.BookRepository;
import com.smartlib.repository.CopyRepository;
import com.smartlib.repository.DigitalResourceRepository;
import com.smartlib.repository.LoanRepository;
import com.smartlib.repository.ResourceReadRepository;
import com.smartlib.repository.WaitlistRepository;
import com.smartlib.exception.BusinessRuleException;
import com.smartlib.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * SmartBridge: librarian-curated legal links that give students something to
 * read while a physical copy is unavailable. Only links are stored here.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DigitalResourceService {

    static final List<LoanStatus> ACTIVE_WAIT_STATUSES = List.of(LoanStatus.WAITLISTED);

    private final DigitalResourceRepository resourceRepository;
    private final ResourceReadRepository readRepository;
    private final BookRepository bookRepository;
    private final CopyRepository copyRepository;
    private final WaitlistRepository waitlistRepository;
    private final LoanRepository loanRepository;
    private final NotificationService notificationService;
    private final MongoTemplate mongoTemplate;
    private final AppProperties app;

    // ─────────── librarian CRUD ───────────

    public BridgeDtos.ResourceResponse create(String librarianId, BridgeDtos.ResourceRequest request) {
        ValidatedResource value = validate(request, null);
        DigitalResource resource = resourceRepository.save(DigitalResource.builder()
                .title(value.title())
                .description(value.description())
                .type(value.type())
                .url(value.url())
                .source(value.source())
                .scope(value.scope())
                .bookId(value.bookId())
                .subject(value.subject())
                .addedBy(librarianId)
                .createdAt(Instant.now())
                .active(true)
                .clickCount(0)
                .build());
        notifyWaitingStudentsForResource(resource);
        log.info("SmartBridge resource created: {} ({})", resource.getTitle(), resource.getId());
        return toLibrarianResponse(resource);
    }

    public BridgeDtos.ResourceResponse update(String id, BridgeDtos.ResourceRequest request) {
        DigitalResource resource = requireResource(id);
        ValidatedResource value = validate(request, id);
        resource.setTitle(value.title());
        resource.setDescription(value.description());
        resource.setType(value.type());
        resource.setUrl(value.url());
        resource.setSource(value.source());
        resource.setScope(value.scope());
        resource.setBookId(value.bookId());
        resource.setSubject(value.subject());
        resource = resourceRepository.save(resource);
        return toLibrarianResponse(resource);
    }

    public void softDelete(String id) {
        DigitalResource resource = requireResource(id);
        resource.setActive(false);
        resourceRepository.save(resource);
    }

    public PageResponse<BridgeDtos.ResourceResponse> list(String bookId, String subject,
                                                          ResourceType type, boolean includeInactive,
                                                          int page, int size) {
        int p = Math.max(0, page);
        int s = Math.max(1, Math.min(100, size));
        List<Criteria> clauses = new ArrayList<>();
        if (!includeInactive) {
            clauses.add(Criteria.where("active").is(true));
        }
        if (StringUtils.hasText(bookId)) {
            clauses.add(Criteria.where("bookId").is(bookId.trim()));
        }
        if (StringUtils.hasText(subject)) {
            clauses.add(Criteria.where("subject").is(subject.trim()));
        }
        if (type != null) {
            clauses.add(Criteria.where("type").is(type));
        }
        Criteria criteria = clauses.isEmpty()
                ? new Criteria()
                : new Criteria().andOperator(clauses.toArray(new Criteria[0]));
        Query base = Query.query(criteria);
        long total = mongoTemplate.count(base, DigitalResource.class);
        Query pageQuery = base.with(PageRequest.of(p, s, Sort.by(Sort.Direction.DESC, "createdAt")));
        List<BridgeDtos.ResourceResponse> items = mongoTemplate.find(pageQuery, DigitalResource.class)
                .stream().map(this::toLibrarianResponse).collect(Collectors.toList());
        return PageResponse.of(items, p, s, total);
    }

    // ─────────── student feed ───────────

    public BridgeDtos.ForBookResponse forBook(String studentId, String bookId) {
        Book book = requireBook(bookId);
        List<DigitalResource> resources = new ArrayList<>();
        resources.addAll(resourceRepository.findByBookIdAndActiveTrueOrderByCreatedAtAsc(book.getId()));
        if (StringUtils.hasText(book.getSubject())) {
            resources.addAll(resourceRepository
                    .findBySubjectAndActiveTrueOrderByCreatedAtAsc(book.getSubject()));
        }

        int limit = Math.max(0, app.getBridge().getMaxResourcesShown());
        List<DigitalResource> visible = resources.stream().limit(limit).toList();
        Set<String> readResourceIds = readRepository
                .findByStudentIdAndResourceIdIn(studentId, visible.stream().map(DigitalResource::getId).toList())
                .stream().map(ResourceRead::getResourceId).collect(Collectors.toSet());

        List<BridgeDtos.StudentResourceItem> items = new ArrayList<>();
        for (DigitalResource resource : visible) {
            items.add(toStudentResource(resource, readResourceIds.contains(resource.getId())));
        }

        if (items.size() < limit && StringUtils.hasText(book.getSubject())) {
            List<Book> alternatives = bookRepository.findBySubjectOrderByTitleAsc(book.getSubject()).stream()
                    .filter(candidate -> !candidate.getId().equals(book.getId()))
                    .filter(candidate -> availableCopies(candidate.getId()) > 0)
                    .limit(limit - items.size())
                    .toList();
            for (Book alternative : alternatives) {
                BridgeDtos.StudentResourceItem item = new BridgeDtos.StudentResourceItem();
                item.setKind("AVAILABLE_BOOK");
                item.setId(alternative.getId());
                item.setBookId(alternative.getId());
                item.setTitle(alternative.getTitle());
                item.setBookTitle(alternative.getTitle());
                item.setSubject(alternative.getSubject());
                item.setAvailableCopies(availableCopies(alternative.getId()));
                items.add(item);
            }
        }

        BridgeDtos.ForBookResponse response = new BridgeDtos.ForBookResponse();
        response.setBookId(book.getId());
        response.setBookTitle(book.getTitle());
        response.setItems(items);
        response.setMessage(items.isEmpty()
                ? "No free material for this book yet."
                : "Free and legal resources curated by your library.");
        return response;
    }

    public BridgeDtos.OpenedResourceResponse open(String id) {
        DigitalResource resource = resourceRepository.findById(id)
                .filter(DigitalResource::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Resource not found: " + id));
        mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(resource.getId()).and("active").is(true)),
                new Update().inc("clickCount", 1),
                DigitalResource.class);
        BridgeDtos.OpenedResourceResponse response = new BridgeDtos.OpenedResourceResponse();
        response.setUrl(resource.getUrl());
        return response;
    }

    public BridgeDtos.MarkReadResponse markRead(String studentId, String resourceId) {
        DigitalResource resource = resourceRepository.findById(resourceId)
                .filter(DigitalResource::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Resource not found: " + resourceId));

        if (readRepository.existsByStudentIdAndResourceId(studentId, resourceId)) {
            throw new BusinessRuleException("Already marked as read.");
        }
        if (!studentIsWaitingForResource(studentId, resource)) {
            throw new BusinessRuleException(
                    "Mark as read is available while you are waiting for this book or subject.");
        }

        int award = Math.max(0, app.getBridge().getPointsPerResource());
        Instant today = LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant();
        int earnedToday = readRepository.findByStudentIdAndReadDateGreaterThanEqual(studentId, today)
                .stream().mapToInt(ResourceRead::getPointsAwarded).sum();
        if (earnedToday + award > app.getBridge().getMaxPointsPerDay()) {
            throw new BusinessRuleException(
                    "Daily SmartBridge points limit reached (" + app.getBridge().getMaxPointsPerDay() + ").");
        }

        ResourceRead read = ResourceRead.builder()
                .studentId(studentId)
                .resourceId(resourceId)
                .readDate(Instant.now())
                .pointsAwarded(award)
                .build();
        try {
            readRepository.save(read);
        } catch (DuplicateKeyException e) {
            throw new BusinessRuleException("Already marked as read.");
        }

        User updated = mongoTemplate.findAndModify(
                Query.query(Criteria.where("_id").is(studentId)),
                new Update().inc("points", award),
                FindAndModifyOptions.options().returnNew(true),
                User.class);

        BridgeDtos.MarkReadResponse response = new BridgeDtos.MarkReadResponse();
        response.setPointsAwarded(award);
        response.setTotalPoints(updated != null ? updated.getPoints() : 0);
        response.setMessage("Marked as read. +" + award + " points awarded.");
        return response;
    }

    public List<BridgeDtos.MyReadResponse> myReads(String studentId) {
        List<ResourceRead> reads = readRepository.findByStudentIdOrderByReadDateDesc(studentId);
        if (reads.isEmpty()) {
            return List.of();
        }
        Map<String, DigitalResource> resources = resourceRepository
                .findAllById(reads.stream().map(ResourceRead::getResourceId).toList())
                .stream().collect(Collectors.toMap(DigitalResource::getId, r -> r));
        return reads.stream().map(read -> {
            DigitalResource resource = resources.get(read.getResourceId());
            BridgeDtos.MyReadResponse item = new BridgeDtos.MyReadResponse();
            item.setResourceId(read.getResourceId());
            item.setReadDate(read.getReadDate());
            item.setPointsAwarded(read.getPointsAwarded());
            if (resource != null) {
                item.setTitle(resource.getTitle());
                item.setType(resource.getType());
                item.setUrl(resource.getUrl());
                item.setSource(resource.getSource());
                item.setBookId(resource.getBookId());
                item.setSubject(resource.getSubject());
                if (resource.getBookId() != null) {
                    item.setBookTitle(bookRepository.findById(resource.getBookId())
                            .map(Book::getTitle).orElse(null));
                }
            }
            return item;
        }).toList();
    }

    // ─────────── librarian stats / curation ───────────

    public BridgeDtos.StatsResponse stats() {
        BridgeDtos.StatsResponse response = new BridgeDtos.StatsResponse();

        Map<String, Long> byType = new LinkedHashMap<>();
        for (ResourceType type : ResourceType.values()) {
            byType.put(type.name(), resourceRepository.countByTypeAndActiveTrue(type));
        }
        response.setByType(byType);

        List<BridgeDtos.OpenedResource> mostOpened = resourceRepository
                .findTop5ByActiveTrueOrderByClickCountDesc().stream().map(resource -> {
                    BridgeDtos.OpenedResource opened = new BridgeDtos.OpenedResource();
                    opened.setId(resource.getId());
                    opened.setTitle(resource.getTitle());
                    opened.setType(resource.getType());
                    opened.setClickCount(resource.getClickCount());
                    return opened;
                }).toList();
        response.setMostOpened(mostOpened);

        List<String> bookIds = mongoTemplate.findDistinct(
                Query.query(Criteria.where("active").is(true)
                        .and("scope").is(ResourceScope.BOOK)
                        .and("bookId").ne(null)),
                "bookId", DigitalResource.class, String.class);
        response.setBooksWithResources(bookIds.stream().filter(Objects::nonNull).distinct().count());

        List<BridgeDtos.CurationItem> curation = curationItems();
        response.setCurationTodo(curation.stream().limit(10).toList());
        return response;
    }

    public long countWaitlistedBooksWithoutResource() {
        return curationItems().size();
    }

    private List<BridgeDtos.CurationItem> curationItems() {
        List<BridgeDtos.CurationItem> items = new ArrayList<>();
        for (Book book : bookRepository.findAll()) {
            long waiting = waitlistRepository.countByBookIdAndStatus(book.getId(), WaitlistStatus.WAITING);
            if (waiting <= 0 || hasResourceForBookOrSubject(book)) {
                continue;
            }
            BridgeDtos.CurationItem item = new BridgeDtos.CurationItem();
            item.setBookId(book.getId());
            item.setTitle(book.getTitle());
            item.setSubject(book.getSubject());
            item.setWaitlistSize(waiting);
            items.add(item);
        }
        items.sort(Comparator.comparingLong(BridgeDtos.CurationItem::getWaitlistSize).reversed());
        return items;
    }

    // ─────────── integration hooks ───────────

    public boolean hasResourceForBookOrSubject(Book book) {
        if (book == null) {
            return false;
        }
        return resourceRepository.existsByBookIdAndActiveTrue(book.getId())
                || (StringUtils.hasText(book.getSubject())
                    && resourceRepository.existsBySubjectAndActiveTrue(book.getSubject()));
    }

    /**
     * Called once when a student joins a waitlist. Returns whether the response
     * should advertise the bridge and sends exactly one notification.
     */
    public boolean notifyBridgeForWaitlistJoin(Book book, String studentId, String loanId) {
        if (!hasResourceForBookOrSubject(book)) {
            return false;
        }
        notificationService.createBridgeAvailable(studentId, book.getTitle(), loanId, null);
        return true;
    }

    private void notifyWaitingStudentsForResource(DigitalResource resource) {
        if (resource.getScope() != ResourceScope.BOOK || !StringUtils.hasText(resource.getBookId())) {
            return;
        }
        String bookTitle = bookRepository.findById(resource.getBookId())
                .map(Book::getTitle).orElse("this book");
        Set<String> studentIds = new LinkedHashSet<>();
        String firstLoanId = null;
        for (WaitlistEntry entry : waitlistRepository
                .findByBookIdAndStatusOrderByJoinedAtAsc(resource.getBookId(), WaitlistStatus.WAITING)) {
            if (studentIds.add(entry.getStudentId()) && firstLoanId == null) {
                firstLoanId = entry.getLoanId();
            }
        }
        for (String studentId : studentIds) {
            if (notificationService.hasBridgeNotificationForResource(studentId, resource.getId())) {
                continue;
            }
            notificationService.createBridgeAvailable(studentId, bookTitle, firstLoanId, resource.getId());
        }
    }

    // ─────────── validation / mapping ───────────

    private ValidatedResource validate(BridgeDtos.ResourceRequest request, String currentId) {
        if (request == null) {
            throw new BusinessRuleException("Resource details are required.");
        }
        String title = trim(request.getTitle());
        if (!StringUtils.hasText(title) || title.length() > 150) {
            throw new BusinessRuleException("Title is required and must be 150 characters or fewer.");
        }
        String description = trim(request.getDescription());
        if (description != null && description.length() > 500) {
            throw new BusinessRuleException("Description must be 500 characters or fewer.");
        }
        if (request.getType() == null) {
            throw new BusinessRuleException("Resource type is required.");
        }
        if (request.getScope() == null) {
            throw new BusinessRuleException("Resource scope is required.");
        }
        String url = trim(request.getUrl());
        validateUrl(url);
        String source = trim(request.getSource());
        if (source == null) {
            source = "Library curated";
        }
        if (source.length() > 120) {
            throw new BusinessRuleException("Source must be 120 characters or fewer.");
        }

        String bookId = null;
        String subject = null;
        if (request.getScope() == ResourceScope.BOOK) {
            bookId = trim(request.getBookId());
            if (!StringUtils.hasText(bookId)) {
                throw new BusinessRuleException("Choose a book for a book-scoped resource.");
            }
            String requestedBookId = bookId;
            Book book = bookRepository.findById(requestedBookId)
                    .orElseThrow(() -> new ResourceNotFoundException("Book not found: " + requestedBookId));
            bookId = book.getId();
            boolean duplicate = currentId == null
                    ? resourceRepository.existsByUrlAndBookId(url, bookId)
                    : resourceRepository.existsByUrlAndBookIdAndIdNot(url, bookId, currentId);
            if (duplicate) {
                throw new BusinessRuleException("This URL is already saved for that book.");
            }
        } else {
            subject = trim(request.getSubject());
            if (!StringUtils.hasText(subject)) {
                throw new BusinessRuleException("Choose a subject for a subject-scoped resource.");
            }
            if (!bookRepository.existsBySubject(subject)) {
                throw new BusinessRuleException("Subject not found in the catalogue: " + subject);
            }
            boolean duplicate = currentId == null
                    ? resourceRepository.existsByUrlAndSubject(url, subject)
                    : resourceRepository.existsByUrlAndSubjectAndIdNot(url, subject, currentId);
            if (duplicate) {
                throw new BusinessRuleException("This URL is already saved for that subject.");
            }
        }
        return new ValidatedResource(title, description, request.getType(), url, source,
                request.getScope(), bookId, subject);
    }

    private void validateUrl(String url) {
        if (!StringUtils.hasText(url)) {
            throw new BusinessRuleException("A resource URL is required.");
        }
        if (url.length() > 500) {
            throw new BusinessRuleException("URL must be 500 characters or fewer.");
        }
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            if (scheme == null || uri.getHost() == null
                    || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                throw new BusinessRuleException("URL must be an absolute http or https link.");
            }
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("URL must be an absolute http or https link.");
        }
    }

    private boolean studentIsWaitingForResource(String studentId, DigitalResource resource) {
        List<Loan> waiting = loanRepository.findByStudentIdAndStatusIn(studentId, ACTIVE_WAIT_STATUSES);
        if (waiting.isEmpty()) {
            return false;
        }
        if (resource.getScope() == ResourceScope.BOOK) {
            return waiting.stream().anyMatch(loan -> Objects.equals(loan.getBookId(), resource.getBookId()));
        }
        if (!StringUtils.hasText(resource.getSubject())) {
            return false;
        }
        return waiting.stream().anyMatch(loan -> bookRepository.findById(loan.getBookId())
                .map(book -> resource.getSubject().equals(book.getSubject()))
                .orElse(false));
    }

    private DigitalResource requireResource(String id) {
        return resourceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Resource not found: " + id));
    }

    private Book requireBook(String bookId) {
        return bookRepository.findById(bookId)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found: " + bookId));
    }

    private long availableCopies(String bookId) {
        return copyRepository.countByBookIdAndStatus(bookId, CopyStatus.AVAILABLE);
    }

    private String trim(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = value.trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    private BridgeDtos.ResourceResponse toLibrarianResponse(DigitalResource resource) {
        BridgeDtos.ResourceResponse response = new BridgeDtos.ResourceResponse();
        response.setId(resource.getId());
        response.setTitle(resource.getTitle());
        response.setDescription(resource.getDescription());
        response.setType(resource.getType());
        response.setUrl(resource.getUrl());
        response.setSource(resource.getSource());
        response.setScope(resource.getScope());
        response.setBookId(resource.getBookId());
        response.setBookTitle(resource.getBookId() == null ? null
                : bookRepository.findById(resource.getBookId()).map(Book::getTitle).orElse(null));
        response.setSubject(resource.getSubject());
        response.setAddedBy(resource.getAddedBy());
        response.setCreatedAt(resource.getCreatedAt());
        response.setActive(resource.isActive());
        response.setClickCount(resource.getClickCount());
        return response;
    }

    private BridgeDtos.StudentResourceItem toStudentResource(DigitalResource resource, boolean alreadyRead) {
        BridgeDtos.StudentResourceItem item = new BridgeDtos.StudentResourceItem();
        item.setKind("RESOURCE");
        item.setId(resource.getId());
        item.setResourceId(resource.getId());
        item.setTitle(resource.getTitle());
        item.setDescription(resource.getDescription());
        item.setType(resource.getType());
        item.setUrl(resource.getUrl());
        item.setSource(resource.getSource());
        item.setScope(resource.getScope());
        item.setBookId(resource.getBookId());
        item.setBookTitle(resource.getBookId() == null ? null
                : bookRepository.findById(resource.getBookId()).map(Book::getTitle).orElse(null));
        item.setSubject(resource.getSubject());
        item.setAlreadyRead(alreadyRead);
        return item;
    }

    private record ValidatedResource(String title, String description, ResourceType type, String url,
                                     String source, ResourceScope scope, String bookId, String subject) {
    }
}
