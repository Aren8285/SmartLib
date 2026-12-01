package com.smartlib;

import com.smartlib.config.AppProperties;
import com.smartlib.dto.BridgeDtos;
import com.smartlib.exception.BusinessRuleException;
import com.smartlib.exception.ResourceNotFoundException;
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
import com.smartlib.service.DigitalResourceService;
import com.smartlib.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class DigitalResourceServiceTest {

    private DigitalResourceRepository resourceRepository;
    private ResourceReadRepository readRepository;
    private BookRepository bookRepository;
    private CopyRepository copyRepository;
    private WaitlistRepository waitlistRepository;
    private LoanRepository loanRepository;
    private NotificationService notificationService;
    private MongoTemplate mongoTemplate;
    private AppProperties app;
    private DigitalResourceService service;

    @BeforeEach
    void setup() {
        resourceRepository = mock(DigitalResourceRepository.class);
        readRepository = mock(ResourceReadRepository.class);
        bookRepository = mock(BookRepository.class);
        copyRepository = mock(CopyRepository.class);
        waitlistRepository = mock(WaitlistRepository.class);
        loanRepository = mock(LoanRepository.class);
        notificationService = mock(NotificationService.class);
        mongoTemplate = mock(MongoTemplate.class);
        app = new AppProperties();
        service = new DigitalResourceService(resourceRepository, readRepository, bookRepository,
                copyRepository, waitlistRepository, loanRepository, notificationService,
                mongoTemplate, app);
    }

    private BridgeDtos.ResourceRequest request(ResourceScope scope, String url) {
        BridgeDtos.ResourceRequest request = new BridgeDtos.ResourceRequest();
        request.setTitle("  Free reading  ");
        request.setDescription("  A legal free link  ");
        request.setType(ResourceType.OPEN_ACCESS);
        request.setUrl(url);
        request.setSource("  Open Library  ");
        request.setScope(scope);
        request.setBookId(scope == ResourceScope.BOOK ? "book1" : null);
        request.setSubject(scope == ResourceScope.SUBJECT ? "Computer Science" : null);
        return request;
    }

    private Book book(String id, String title) {
        return Book.builder().id(id).title(title).author("Author")
                .subject("Computer Science").build();
    }

    @Test
    void createRejectsJavascriptAndDataSchemes() {
        when(bookRepository.findById("book1")).thenReturn(Optional.of(book("book1", "Clean Code")));

        assertThatThrownBy(() -> service.create("lib1",
                request(ResourceScope.BOOK, "javascript:alert(1)")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("http or https");

        assertThatThrownBy(() -> service.create("lib1",
                request(ResourceScope.BOOK, "data:text/html,hello")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("http or https");
    }

    @Test
    void createRejectsDuplicateUrlForTheSameBook() {
        when(bookRepository.findById("book1")).thenReturn(Optional.of(book("book1", "Clean Code")));
        when(resourceRepository.existsByUrlAndBookId("https://example.org/book", "book1"))
                .thenReturn(true);

        assertThatThrownBy(() -> service.create("lib1",
                request(ResourceScope.BOOK, "https://example.org/book")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("already saved");
    }

    @Test
    void bookScopeRequiresAnExistingBookAndSubjectScopeRequiresAnExistingSubject() {
        when(bookRepository.findById("book1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.create("lib1",
                request(ResourceScope.BOOK, "https://example.org/book")))
                .isInstanceOf(ResourceNotFoundException.class);

        when(bookRepository.existsBySubject("Computer Science")).thenReturn(false);
        assertThatThrownBy(() -> service.create("lib1",
                request(ResourceScope.SUBJECT, "https://example.org/subject")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Subject not found");
    }

    @Test
    void forBookReturnsBookThenSubjectThenAvailableAlternativesAndCapsResults() {
        app.getBridge().setMaxResourcesShown(3);
        Book current = book("book1", "Clean Code");
        Book alternative = book("book2", "Refactoring");
        DigitalResource bookResource = DigitalResource.builder().id("r1").title("Book link")
                .type(ResourceType.OPEN_ACCESS).url("https://example.org/1")
                .source("Source").scope(ResourceScope.BOOK).bookId("book1").active(true).build();
        DigitalResource subjectResource = DigitalResource.builder().id("r2").title("Subject link")
                .type(ResourceType.COURSE_NOTES).url("https://example.org/2")
                .source("Source").scope(ResourceScope.SUBJECT).subject("Computer Science")
                .active(true).build();

        when(bookRepository.findById("book1")).thenReturn(Optional.of(current));
        when(resourceRepository.findByBookIdAndActiveTrueOrderByCreatedAtAsc("book1"))
                .thenReturn(List.of(bookResource));
        when(resourceRepository.findBySubjectAndActiveTrueOrderByCreatedAtAsc("Computer Science"))
                .thenReturn(List.of(subjectResource));
        when(readRepository.findByStudentIdAndResourceIdIn(eq("student1"), any()))
                .thenReturn(List.of());
        when(bookRepository.findBySubjectOrderByTitleAsc("Computer Science"))
                .thenReturn(List.of(current, alternative));
        when(copyRepository.countByBookIdAndStatus("book1", CopyStatus.AVAILABLE)).thenReturn(0L);
        when(copyRepository.countByBookIdAndStatus("book2", CopyStatus.AVAILABLE)).thenReturn(2L);

        BridgeDtos.ForBookResponse response = service.forBook("student1", "book1");

        assertThat(response.getItems()).hasSize(3);
        assertThat(response.getItems().get(0).getKind()).isEqualTo("RESOURCE");
        assertThat(response.getItems().get(0).getResourceId()).isEqualTo("r1");
        assertThat(response.getItems().get(1).getResourceId()).isEqualTo("r2");
        assertThat(response.getItems().get(2).getKind()).isEqualTo("AVAILABLE_BOOK");
        assertThat(response.getItems().get(2).getBookId()).isEqualTo("book2");
        assertThat(response.getItems()).noneMatch(item -> "inactive".equals(item.getTitle()));
    }

    @Test
    void markReadAwardsPointsOnceAndReturnsTheNewTotal() {
        DigitalResource resource = DigitalResource.builder().id("r1").title("Link")
                .type(ResourceType.OPEN_ACCESS).url("https://example.org").active(true)
                .scope(ResourceScope.BOOK).bookId("book1").build();
        Loan waiting = Loan.builder().id("loan1").studentId("student1").bookId("book1")
                .status(LoanStatus.WAITLISTED).build();
        when(resourceRepository.findById("r1")).thenReturn(Optional.of(resource));
        when(readRepository.existsByStudentIdAndResourceId("student1", "r1")).thenReturn(false);
        when(loanRepository.findByStudentIdAndStatusIn("student1", List.of(LoanStatus.WAITLISTED)))
                .thenReturn(List.of(waiting));
        when(readRepository.findByStudentIdAndReadDateGreaterThanEqual(eq("student1"), any()))
                .thenReturn(List.of());
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(User.class)))
                .thenReturn(User.builder().id("student1").points(12).build());

        BridgeDtos.MarkReadResponse response = service.markRead("student1", "r1");

        assertThat(response.getPointsAwarded()).isEqualTo(2);
        assertThat(response.getTotalPoints()).isEqualTo(12);
        verify(readRepository).save(any(ResourceRead.class));
    }

    @Test
    void markReadRejectsASecondCompletionForTheSameResource() {
        DigitalResource resource = DigitalResource.builder().id("r1").active(true)
                .scope(ResourceScope.BOOK).bookId("book1").build();
        when(resourceRepository.findById("r1")).thenReturn(Optional.of(resource));
        when(readRepository.existsByStudentIdAndResourceId("student1", "r1")).thenReturn(true);

        assertThatThrownBy(() -> service.markRead("student1", "r1"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Already marked as read");
        verify(readRepository, never()).save(any());
    }

    @Test
    void markReadRequiresAWaitlistEntryForTheBookOrSubject() {
        DigitalResource resource = DigitalResource.builder().id("r1").active(true)
                .scope(ResourceScope.BOOK).bookId("book1").build();
        Loan unrelated = Loan.builder().id("loan1").studentId("student1").bookId("book2")
                .status(LoanStatus.WAITLISTED).build();
        when(resourceRepository.findById("r1")).thenReturn(Optional.of(resource));
        when(readRepository.existsByStudentIdAndResourceId("student1", "r1")).thenReturn(false);
        when(loanRepository.findByStudentIdAndStatusIn("student1", List.of(LoanStatus.WAITLISTED)))
                .thenReturn(List.of(unrelated));

        assertThatThrownBy(() -> service.markRead("student1", "r1"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("while you are waiting");
    }

    @Test
    void markReadEnforcesTheDailyPointsCap() {
        DigitalResource resource = DigitalResource.builder().id("r1").active(true)
                .scope(ResourceScope.BOOK).bookId("book1").build();
        Loan waiting = Loan.builder().id("loan1").studentId("student1").bookId("book1")
                .status(LoanStatus.WAITLISTED).build();
        when(resourceRepository.findById("r1")).thenReturn(Optional.of(resource));
        when(readRepository.existsByStudentIdAndResourceId("student1", "r1")).thenReturn(false);
        when(loanRepository.findByStudentIdAndStatusIn("student1", List.of(LoanStatus.WAITLISTED)))
                .thenReturn(List.of(waiting));
        when(readRepository.findByStudentIdAndReadDateGreaterThanEqual(eq("student1"), any()))
                .thenReturn(List.of(ResourceRead.builder().pointsAwarded(6).build()));

        assertThatThrownBy(() -> service.markRead("student1", "r1"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Daily SmartBridge");
        verify(readRepository, never()).save(any());
    }

    @Test
    void concurrentDuplicateCompletionDoesNotAwardPointsTwice() {
        DigitalResource resource = DigitalResource.builder().id("r1").active(true)
                .scope(ResourceScope.BOOK).bookId("book1").build();
        Loan waiting = Loan.builder().id("loan1").studentId("student1").bookId("book1")
                .status(LoanStatus.WAITLISTED).build();
        when(resourceRepository.findById("r1")).thenReturn(Optional.of(resource));
        when(readRepository.existsByStudentIdAndResourceId("student1", "r1")).thenReturn(false);
        when(loanRepository.findByStudentIdAndStatusIn("student1", List.of(LoanStatus.WAITLISTED)))
                .thenReturn(List.of(waiting));
        when(readRepository.findByStudentIdAndReadDateGreaterThanEqual(eq("student1"), any()))
                .thenReturn(List.of());
        when(readRepository.save(any(ResourceRead.class)))
                .thenThrow(new DuplicateKeyException("duplicate read"));

        assertThatThrownBy(() -> service.markRead("student1", "r1"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Already marked as read");
        verify(mongoTemplate, never()).findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(User.class));
    }

    @Test
    void addingABookResourceNotifiesEveryWaitingStudentOncePerResource() {
        Book book = book("book1", "Clean Code");
        when(bookRepository.findById("book1")).thenReturn(Optional.of(book));
        when(resourceRepository.existsByUrlAndBookId("https://example.org/book", "book1"))
                .thenReturn(false);
        when(resourceRepository.save(any(DigitalResource.class))).thenAnswer(invocation -> {
            DigitalResource resource = invocation.getArgument(0);
            resource.setId("r1");
            return resource;
        });
        when(waitlistRepository.findByBookIdAndStatusOrderByJoinedAtAsc("book1", WaitlistStatus.WAITING))
                .thenReturn(List.of(
                        WaitlistEntry.builder().studentId("student1").loanId("loan1").build(),
                        WaitlistEntry.builder().studentId("student2").loanId("loan2").build(),
                        WaitlistEntry.builder().studentId("student1").loanId("loan1").build()));
        when(notificationService.hasBridgeNotificationForResource(anyString(), anyString()))
                .thenReturn(false);
        when(copyRepository.countByBookIdAndStatus(anyString(), any(CopyStatus.class))).thenReturn(0L);

        service.create("lib1", request(ResourceScope.BOOK, "https://example.org/book"));

        verify(notificationService, times(2)).createBridgeAvailable(anyString(), eq("Clean Code"),
                anyString(), eq("r1"));
    }

    @Test
    void joiningAWailistSendsOneBridgeNotificationWhenAResourceExists() {
        Book book = book("book1", "Clean Code");
        when(resourceRepository.existsByBookIdAndActiveTrue("book1")).thenReturn(true);

        boolean available = service.notifyBridgeForWaitlistJoin(book, "student1", "loan1");

        assertThat(available).isTrue();
        verify(notificationService).createBridgeAvailable(
                "student1", "Clean Code", "loan1", null);
    }

    @Test
    void joiningAWailistSendsNoNotificationWhenNoResourceExists() {
        Book book = book("book1", "Clean Code");
        when(resourceRepository.existsByBookIdAndActiveTrue("book1")).thenReturn(false);
        when(resourceRepository.existsBySubjectAndActiveTrue("Computer Science")).thenReturn(false);

        boolean available = service.notifyBridgeForWaitlistJoin(book, "student1", "loan1");

        assertThat(available).isFalse();
        verify(notificationService, never()).createBridgeAvailable(anyString(), anyString(),
                anyString(), anyString());
    }
}
