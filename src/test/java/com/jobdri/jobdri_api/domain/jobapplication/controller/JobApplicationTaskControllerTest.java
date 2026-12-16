package com.jobdri.jobdri_api.domain.jobapplication.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationCreateRequest;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationChecklistItem;
import com.jobdri.jobdri_api.domain.jobapplication.repository.JobApplicationRepository;
import com.jobdri.jobdri_api.domain.jobapplication.repository.JobApplicationTaskRepository;
import com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationService;
import com.jobdri.jobdri_api.domain.user.entity.User;
import com.jobdri.jobdri_api.domain.user.repository.UserRepository;
import com.jobdri.jobdri_api.global.security.UserDetailsImpl;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class JobApplicationTaskControllerTest {
    private static final String INCOMPLETE_TASKS = "/api/job-applications/tasks/incomplete";
    private static final String APPLICATION = "/api/job-applications/{applicationId}";
    private static final String TASKS = APPLICATION + "/tasks";
    private static final String TASK = TASKS + "/{taskId}";
    private static final String COMPLETION = TASK + "/completion";
    private static final String TITLE_ONLY = """
            {"title":"Prepare application"}
            """;

    @MockitoBean Clock clock;
    private Instant now;

    /** Starts every test at Seoul noon, including requests handled by the service. */
    @BeforeEach
    void resetClock() {
        ZoneId seoul = ZoneId.of("Asia/Seoul");
        now = LocalDateTime.of(2026, 12, 15, 12, 0).atZone(seoul).toInstant();
        when(clock.getZone()).thenReturn(seoul);
        when(clock.withZone(seoul)).thenReturn(clock);
        when(clock.instant()).thenAnswer(invocation -> now);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired JobApplicationService applicationService;
    @Autowired JobApplicationRepository applications;
    @Autowired JobApplicationTaskRepository tasks;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    /** Exercises the full task lifecycle while keeping the original card checklist intact. */
    @Test
    void createsReadsUpdatesCompletesAndDeletesTaskWithoutChangingLegacyChecklist() throws Exception {
        User owner = owner();
        long applicationId = application(owner);
        var card = applications.findById(applicationId).orElseThrow();
        card.replaceChecklistItems(List.of(JobApplicationChecklistItem.create(card, "Legacy item", true, 0)));
        long taskId = createTask(owner, applicationId, """
                {
                  "title":" Prepare application ",
                  "dueDate":"2026-11-15",
                  "memo":"Check the posting",
                  "checklistItems":[{"content":"Draft","completed":true},{"content":"Review"}]
                }
                """);
        flushAndClear();

        mvc.perform(get(TASKS, applicationId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].taskId").value(taskId))
                .andExpect(jsonPath("$.result[0].title").value("Prepare application"))
                .andExpect(jsonPath("$.result[0].dueDate").value("2026-11-15"))
                .andExpect(jsonPath("$.result[0].memo").value("Check the posting"))
                .andExpect(jsonPath("$.result[0].completed").value(false))
                .andExpect(jsonPath("$.result[0].checklistItems[0].content").value("Draft"))
                .andExpect(jsonPath("$.result[0].checklistItems[1].content").value("Review"))
                .andExpect(jsonPath("$.result[0].completedChecklistCount").value(1))
                .andExpect(jsonPath("$.result[0].totalChecklistCount").value(2));

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(json(patch(COMPLETION, applicationId, taskId), owner, "{\"completed\":true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.completed").value(true))
                    .andExpect(jsonPath("$.result.completedChecklistCount").value(1));
        }
        flushAndClear();

        mvc.perform(json(put(TASK, applicationId, taskId), owner, """
                        {"title":"Submit application","checklistItems":[{"content":"Submit","completed":true}]}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.completed").value(true))
                .andExpect(jsonPath("$.result.dueDate").isEmpty())
                .andExpect(jsonPath("$.result.memo").isEmpty());
        flushAndClear();

        mvc.perform(get(TASK, applicationId, taskId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.title").value("Submit application"))
                .andExpect(jsonPath("$.result.checklistItems[0].content").value("Submit"))
                .andExpect(jsonPath("$.result.totalChecklistCount").value(1));
        mvc.perform(json(patch(COMPLETION, applicationId, taskId), owner, "{\"completed\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.completed").value(false));
        mvc.perform(delete(TASK, applicationId, taskId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk());
        flushAndClear();

        mvc.perform(get(TASK, applicationId, taskId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isNotFound());
        mvc.perform(get(TASKS, applicationId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").isEmpty());
        mvc.perform(get(APPLICATION, applicationId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.checklistItems[0].content").value("Legacy item"))
                .andExpect(jsonPath("$.result.checklistItems[0].completed").value(true));
    }

    /** Verifies a waiting PUT reads committed state after either a PUT or a completion PATCH. */
    @ParameterizedTest(name = "completion PATCH acquires the card lock first: {0}")
    @ValueSource(booleans = {false, true})
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void serializesTaskWritesOnTheCardRow(boolean completionFirst) throws Exception {
        User owner = owner();
        long applicationId = application(owner);
        long taskId = createTask(owner, applicationId, TITLE_ONLY);
        var transaction = new TransactionTemplate(transactionManager);
        var executor = Executors.newSingleThreadExecutor();
        try {
            var secondWrite = transaction.execute(status -> {
                var first = completionFirst
                        ? json(patch(COMPLETION, applicationId, taskId), owner, "{\"completed\":true}")
                        : json(put(TASK, applicationId, taskId), owner, """
                                {"title":"First edit","checklistItems":[{"content":"First item"}]}
                                """);
                assertDoesNotThrow(() -> mvc.perform(first)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.result.completed").value(completionFirst)));
                int lockingSession = jdbc.queryForObject("select session_id()", Integer.class);
                var waitingWrite = executor.submit(() -> mvc.perform(json(put(TASK, applicationId, taskId), owner, """
                                {"title":"Second edit","checklistItems":[{"content":"Second item","completed":true}]}
                                """))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.result.completed").value(completionFirst)));
                awaitBlockedWrite(lockingSession);
                return waitingWrite;
            });
            secondWrite.get(10, TimeUnit.SECONDS);

            mvc.perform(get(TASK, applicationId, taskId).with(user(new UserDetailsImpl(owner))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.title").value("Second edit"))
                    .andExpect(jsonPath("$.result.checklistItems.length()").value(1))
                    .andExpect(jsonPath("$.result.checklistItems[0].content").value("Second item"))
                    .andExpect(jsonPath("$.result.completedChecklistCount").value(1))
                    .andExpect(jsonPath("$.result.completed").value(completionFirst));
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
            transaction.executeWithoutResult(status -> {
                applications.deleteById(applicationId);
                jdbc.update("delete from audit_logs where user_id = ?", owner.getId());
                users.deleteById(owner.getId());
            });
        }
    }

    /** Uses H2 lock metadata to distinguish a blocked database request from a slow thread start. */
    private void awaitBlockedWrite(int lockingSession) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            int blockedSessions = jdbc.queryForObject("""
                    select count(*) from information_schema.sessions
                    where blocker_id = ? and executing_statement ilike '%job_applications%for update%'
                    """, Integer.class, lockingSession);
            if (blockedSessions > 0) {
                return;
            }
            assertDoesNotThrow(() -> Thread.sleep(10));
        }
        throw new AssertionError("The second write did not wait for the first transaction's card lock");
    }

    /** Covers authorization and verifies that a task cannot be reached through another card. */
    @Test
    void rejectsUnauthenticatedForeignAndMismatchedTaskRequests() throws Exception {
        User owner = owner();
        User outsider = owner();
        long applicationId = application(owner);
        long anotherApplicationId = application(owner);
        long outsiderApplicationId = application(outsider);
        long taskId = createTask(owner, applicationId, TITLE_ONLY);

        mvc.perform(get(TASKS, applicationId)).andExpect(status().isUnauthorized());
        mvc.perform(get(TASKS, applicationId).with(user(new UserDetailsImpl(outsider))))
                .andExpect(status().isForbidden());
        mvc.perform(json(post(TASKS, applicationId), outsider, TITLE_ONLY)).andExpect(status().isForbidden());
        for (var request : List.of(get(TASK, applicationId, taskId), delete(TASK, applicationId, taskId),
                json(put(TASK, applicationId, taskId), outsider, TITLE_ONLY),
                json(patch(COMPLETION, applicationId, taskId), outsider, "{\"completed\":true}"))) {
            mvc.perform(request.with(user(new UserDetailsImpl(outsider)))).andExpect(status().isForbidden());
        }
        mvc.perform(get(TASK, anotherApplicationId, taskId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isNotFound());
        mvc.perform(delete(TASK, outsiderApplicationId, taskId).with(user(new UserDetailsImpl(outsider))))
                .andExpect(status().isNotFound());
        mvc.perform(get(TASK, applicationId, taskId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.completed").value(false));
    }

    /** Checks validation errors and database cascades when a card is permanently deleted. */
    @Test
    void validatesRequestsAndCascadesPermanentApplicationDeletion() throws Exception {
        User owner = owner();
        long applicationId = application(owner);
        for (String body : List.of(
                "{\"title\":\" \"}",
                "{\"title\":\"Task\",\"dueDate\":\"tomorrow\"}",
                "{\"title\":\"Task\",\"checklistItems\":[null]}",
                "{\"title\":\"Task\",\"checklistItems\":[{\"content\":\" \"}]}")) {
            mvc.perform(json(post(TASKS, applicationId), owner, body)).andExpect(status().isBadRequest());
        }
        long taskId = createTask(owner, applicationId,
                "{\"title\":\"Task\",\"checklistItems\":[{\"content\":\"Draft\"}]}");
        mvc.perform(json(patch(COMPLETION, applicationId, taskId), owner, "{}"))
                .andExpect(status().isBadRequest());
        flushAndClear();

        mvc.perform(delete(APPLICATION, applicationId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk());
        flushAndClear();
        assertThat(tasks.findById(taskId)).isEmpty();
        assertThat(((Number) em.createNativeQuery(
                        "select count(*) from job_application_task_checklist_items where task_id = :id")
                .setParameter("id", taskId).getSingleResult()).longValue()).isZero();
    }

    /** Checks the checklist size boundary on both task write endpoints. */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void limitsChecklistSizeOnCreateAndUpdate(CapturedOutput output) throws Exception {
        User owner = owner();
        long applicationId = application(owner);
        var request = "{\"title\":\"Task\",\"checklistItems\":[%s]}";
        var createBody = request.formatted(String.join(",", Collections.nCopies(100, "{\"content\":\"Original item\"}")));
        var updateBody = request.formatted(String.join(",", Collections.nCopies(100, "{\"content\":\"Updated item\"}")));
        var overLimit = request.formatted(String.join(",", Collections.nCopies(101, "{\"content\":\"Rejected checklist text\"}")));
        long taskId = createTask(owner, applicationId, createBody);
        flushAndClear();

        mvc.perform(get(TASK, applicationId, taskId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.totalChecklistCount").value(100))
                .andExpect(jsonPath("$.result.checklistItems.length()").value(100))
                .andExpect(jsonPath("$.result.checklistItems[*].content", everyItem(is("Original item"))));

        mvc.perform(json(put(TASK, applicationId, taskId), owner, updateBody)).andExpect(status().isOk());
        flushAndClear();

        mvc.perform(get(TASK, applicationId, taskId).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.totalChecklistCount").value(100))
                .andExpect(jsonPath("$.result.checklistItems.length()").value(100))
                .andExpect(jsonPath("$.result.checklistItems[*].content", everyItem(is("Updated item"))));

        for (var write : List.of(post(TASKS, applicationId), put(TASK, applicationId, taskId))) {
            mvc.perform(json(write, owner, overLimit))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error[0]", containsString("[checklistItems]")))
                    .andExpect(jsonPath("$.error[0]", containsString("****")))
                    .andExpect(content().string(not(containsString("Rejected checklist text"))));
        }
        assertThat(output.getAll()).contains("Validation failed: [[checklistItems]", "****")
                .doesNotContain("Rejected checklist text");
    }

    /** Verifies owner scope and progress across cards and excludes completed tasks. */
    @Test
    void listsOnlyOwnedIncompleteTasksAcrossCards() throws Exception {
        User owner = owner();
        User outsider = owner();
        long firstCard = application(owner);
        long secondCard = application(owner);
        long firstTask = createTask(owner, firstCard, """
                {
                  "title":"Review posting",
                  "dueDate":"2026-11-15",
                  "checklistItems":[{"content":"Read","completed":true},{"content":"Review"}]
                }
                """);
        long secondTask = createTask(owner, secondCard, TITLE_ONLY);
        long completed = createTask(owner, firstCard, TITLE_ONLY);
        createTask(outsider, application(outsider), TITLE_ONLY);
        mvc.perform(json(patch(COMPLETION, firstCard, completed), owner, "{\"completed\":true}"))
                .andExpect(status().isOk());
        flushAndClear();

        mvc.perform(get(INCOMPLETE_TASKS).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(2))
                .andExpect(jsonPath("$.result[*].taskId", containsInAnyOrder((int) firstTask, (int) secondTask)))
                .andExpect(jsonPath("$.result[*].jobApplicationId",
                        containsInAnyOrder((int) firstCard, (int) secondCard)))
                .andExpect(jsonPath("$.result[?(@.taskId == %d)].postingName", firstTask).value(is(List.of("Posting"))))
                .andExpect(jsonPath("$.result[?(@.taskId == %d)].companyName", firstTask).value(is(List.of("Company"))))
                .andExpect(jsonPath("$.result[?(@.taskId == %d)].title", firstTask).value(is(List.of("Review posting"))))
                .andExpect(jsonPath("$.result[?(@.taskId == %d)].dueDate", firstTask).value(is(List.of("2026-11-15"))))
                .andExpect(jsonPath("$.result[?(@.taskId == %d)].completedChecklistCount", firstTask).value(is(List.of(1))))
                .andExpect(jsonPath("$.result[?(@.taskId == %d)].totalChecklistCount", firstTask).value(is(List.of(2))))
                .andExpect(jsonPath("$.result[?(@.taskId == %d)].completedChecklistCount", secondTask).value(is(List.of(0))))
                .andExpect(jsonPath("$.result[?(@.taskId == %d)].totalChecklistCount", secondTask).value(is(List.of(0))));
    }

    /** Returns an empty array to an authenticated user without tasks and rejects anonymous access. */
    @Test
    void returnsEmptyIncompleteListAndRequiresAuthentication() throws Exception {
        mvc.perform(get(INCOMPLETE_TASKS).with(user(new UserDetailsImpl(owner()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(is(List.of())));
        mvc.perform(get(INCOMPLETE_TASKS)).andExpect(status().isUnauthorized());
    }

    /** Applies ownership, tab selection and Korean ordering before the home limit. */
    @Test
    void listsHomeTasksAcrossActiveCards() throws Exception {
        String home = "/api/job-applications/tasks/home";
        User owner = owner();
        var principal = new UserDetailsImpl(owner);
        mvc.perform(get(home)).andExpect(status().isUnauthorized());
        mvc.perform(get(home).with(user(principal))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result").isEmpty());
        long card = application(owner);
        long other = application(owner);
        long archived = application(owner);
        User foreign = owner();
        String early = "{\"title\":\"제외\",\"dueDate\":\"2026-01-01\"}";
        createTask(foreign, application(foreign), early);
        createTask(owner, archived, early);
        applications.findById(archived).orElseThrow().archive(LocalDateTime.now(clock));
        long done = createTask(owner, card, early);
        complete(owner, card, done, true);
        createTask(owner, card, TITLE_ONLY);
        createTask(owner, card, "{\"title\":\"다음\",\"dueDate\":\"2026-12-17\"}");
        createTask(owner, card, "{\"title\":\"내일\",\"dueDate\":\"2026-12-16\"}");
        createTask(owner, card, "{\"title\":\"나\",\"dueDate\":\"2026-12-15\"}");
        long first = createTask(owner, other, """
                {"title":"가","dueDate":"2026-12-15","checklistItems":[{"content":"확인","completed":true}]}
                """);
        createTask(owner, card, "{\"title\":\"어제\",\"dueDate\":\"2026-12-14\"}");
        flushAndClear();

        jdbc.update("update job_applications set posting_name = ' ' where id = ?", other);
        mvc.perform(get(home).with(user(principal))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result[1].postingName").value("Company"))
                .andExpect(jsonPath("$.result[*].title").value(is(List.of("어제", "가", "나", "내일"))))
                .andExpect(jsonPath("$.result[1].jobApplicationId").value(other))
                .andExpect(jsonPath("$.result[1].taskId").value(first))
                .andExpect(jsonPath("$.result[1].completedChecklistCount").value(1))
                .andExpect(jsonPath("$.result[1].totalChecklistCount").value(1))
                .andExpect(jsonPath("$.result[1].completed").value(false));
        mvc.perform(get(home).param("filter", "UPCOMING").with(user(principal)))
                .andExpect(jsonPath("$.result[*].title").value(is(List.of("내일", "다음", "Prepare application"))));
        mvc.perform(get(home).param("filter", "COMPLETED").with(user(principal)))
                .andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].taskId").value(done))
                .andExpect(jsonPath("$.result[0].completed").value(true));
        mvc.perform(get(INCOMPLETE_TASKS).with(user(principal)))
                .andExpect(jsonPath("$.result.length()").value(7));
        now = now.plusSeconds(1);
        complete(owner, other, first, true);
        mvc.perform(get(home).param("filter", "TODAY").with(user(principal)))
                .andExpect(jsonPath("$.result[*].title").value(is(List.of("어제", "나"))));
    }

    /** The fourth date can tie across more than four titles, even when all dates are null. */
    @ParameterizedTest
    @ValueSource(strings = {"null", "\"2026-12-16\""})
    void keepsKoreanOrderAcrossHomeCutoff(String date) throws Exception {
        User owner = owner();
        long card = application(owner);
        for (String title : List.of("마", "라", "다", "나", "가")) {
            createTask(owner, card, "{\"title\":\"" + title + "\",\"dueDate\":" + date + "}");
        }
        if (!date.equals("null")) {
            createTask(owner, card, "{\"title\":\"이후\",\"dueDate\":\"2026-12-17\"}");
        }
        flushAndClear();

        var home = get("/api/job-applications/tasks/home").with(user(new UserDetailsImpl(owner)));
        var titles = List.of("가", "나", "다", "라");
        mvc.perform(home).andExpect(status().isOk())
                .andExpect(jsonPath("$.result[*].title").value(is(titles)));
    }

    /** Legacy completions precede recorded timestamps, then the oldest transitions win. */
    @Test
    void limitsCompletedHomeAfterSorting() throws Exception {
        User owner = owner();
        long card = application(owner);
        for (String title : List.of("다", "가", "라", "나", "과거")) {
            long id = createTask(owner, card, "{\"title\":\"" + title + "\"}");
            complete(owner, card, id, true);
            now = now.plusSeconds(1);
        }
        jdbc.update("update job_application_tasks set completed_at = null where job_application_id = ? and title = '과거'", card);
        mvc.perform(get("/api/job-applications/tasks/home").param("filter", "COMPLETED")
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result[*].title").value(is(List.of("과거", "다", "가", "라"))));
    }

    /** Checks the date boundary, note order, retry and restoration after unchecking. */
    @Test
    void filtersTasksAndRestoresRegistrationPosition() throws Exception {
        User owner = owner();
        long card = application(owner);
        LocalDate today = LocalDate.now(clock);
        String dated = "{\"title\":\"Task\",\"dueDate\":\"%s\"}";
        long overdue = createTask(owner, card, dated.formatted(today.minusDays(1)));
        long current = createTask(owner, card, dated.formatted(today));
        long future = createTask(owner, card, dated.formatted(today.plusDays(1)));
        long undated = createTask(owner, card, TITLE_ONLY);
        assertTasks(owner, card, null, undated, future, current, overdue);
        assertTasks(owner, card, "TODAY", current, overdue);
        assertTasks(owner, card, "UPCOMING", undated, future);
        assertTasks(owner, card, "COMPLETED");

        complete(owner, card, current, true);
        var firstCompletion = tasks.findById(current).orElseThrow().getCompletedAt();
        assertThat(firstCompletion).isEqualTo(now);
        now = now.plusSeconds(1);
        complete(owner, card, undated, true);
        now = now.plusSeconds(1);
        complete(owner, card, current, true);
        assertThat(tasks.findById(current).orElseThrow().getCompletedAt()).isEqualTo(firstCompletion);
        assertTasks(owner, card, "ALL", future, overdue, current, undated);
        assertTasks(owner, card, "COMPLETED", current, undated);
        assertTasks(owner, card, "TODAY", overdue);
        assertTasks(owner, card, "UPCOMING", future);
        now = now.plusSeconds(1);
        complete(owner, card, current, false);
        assertThat(tasks.findById(current).orElseThrow().getCompletedAt()).isNull();
        assertTasks(owner, card, null, future, current, overdue, undated);
        now = now.plusSeconds(1);
        complete(owner, card, current, true);
        assertTasks(owner, card, "COMPLETED", undated, current);
        mvc.perform(get(TASKS, card).param("filter", "INVALID").with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isBadRequest());
    }

    /** Keeps archived notes accessible only to their owner and out of the home list. */
    @Test
    void excludesArchivedTasksFromHomeButKeepsDetail() throws Exception {
        User owner = owner();
        long card = application(owner);
        long task = createTask(owner, card, TITLE_ONLY);
        applications.findById(card).orElseThrow().archive(LocalDateTime.now(clock));
        assertTasks(owner, card, "UPCOMING", task);
        mvc.perform(get(TASKS, card).param("filter", "UPCOMING").with(user(new UserDetailsImpl(owner()))))
                .andExpect(status().isForbidden());
        mvc.perform(get(INCOMPLETE_TASKS).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result[0].taskId").value(task));
        mvc.perform(get("/api/job-applications/tasks/home").with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").isEmpty());
    }

    /** Reloads persisted completion state after each transition. */
    private void complete(User owner, long card, long id, boolean completed) throws Exception {
        mvc.perform(json(patch(COMPLETION, card, id), owner, "{\"completed\":" + completed + "}"))
                .andExpect(status().isOk());
        flushAndClear();
    }

    /** Compares all returned task identifiers in display order. */
    private void assertTasks(User owner, long card, String filter, long... ids) throws Exception {
        flushAndClear();
        var request = get(TASKS, card).with(user(new UserDetailsImpl(owner)));
        if (filter != null) {
            request.param("filter", filter);
        }
        var result = mvc.perform(request).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(ids.length));
        for (int i = 0; i < ids.length; i++) {
            result.andExpect(jsonPath("$.result[%d].taskId", i).value(ids[i]));
        }
    }

    /** Creates a task through the API and extracts its identifier for subsequent requests. */
    private long createTask(User owner, long applicationId, String body) throws Exception {
        var response = mvc.perform(json(post(TASKS, applicationId), owner, body))
                .andExpect(status().isOk()).andReturn().getResponse();
        return objectMapper.readTree(response.getContentAsByteArray()).path("result").path("taskId").asLong();
    }

    /** Builds an authenticated JSON request for the given user. */
    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, User owner, String body) {
        return request.with(user(new UserDetailsImpl(owner))).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    /** Persists a unique owner so test cases can run independently. */
    private User owner() {
        return users.saveAndFlush(User.signup("Task user", UUID.randomUUID() + "@example.com", "encoded"));
    }

    /** Creates a card using the same registration service as the HTTP endpoint. */
    private long application(User owner) {
        return applicationService.create(owner, new JobApplicationCreateRequest(
                "Company", "Posting", "Backend", null, null, null, null, null,
                null, null, null, null, null)).getJobApplicationId();
    }

    /** Forces subsequent reads to reload persisted state. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }
}
