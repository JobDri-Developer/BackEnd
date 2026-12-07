package com.jobdri.jobdri_api.domain.jobapplication.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationSort;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationInterview;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationStage;
import com.jobdri.jobdri_api.domain.jobapplication.repository.JobApplicationRepository;
import com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationBoardService;
import com.jobdri.jobdri_api.domain.user.entity.User;
import com.jobdri.jobdri_api.domain.user.repository.UserRepository;
import com.jobdri.jobdri_api.global.security.UserDetailsImpl;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(JobApplicationScheduleControllerTest.FixedClockConfig.class)
@Transactional
class JobApplicationScheduleControllerTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired UserRepository users;
    @Autowired JobApplicationRepository applications;
    @Autowired JobApplicationBoardService board;
    @Autowired EntityManager em;

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock scheduleTestClock() {
            return Clock.fixed(Instant.parse("2026-12-06T15:01:00Z"), ZoneOffset.UTC);
        }
    }

    @Test
    void boardMoveRecordsSeoulDateAndPreservesEveryOtherScheduleWithRevisionConflictProtection() throws Exception {
        User owner = owner();
        long id = create(owner);
        var initial = save(owner, id, 0, null, """
                {"deadlineAt":"2026-12-20T18:00:00","resultAnnouncementOn":"2026-12-30",
                 "finalOutcome":"PASSED","interviews":[{"interviewOn":"2026-12-10","roundLabel":"1차"}]}
                """);
        long revision = initial.path("revision").asLong();
        var movedBoard = move(owner, id, "DOCUMENT");
        var movedCard = movedBoard.path("columns").get(1).path("cards").get(0);
        assertThat(movedCard.path("scheduleBadge").path("text").asText()).isEqualTo("12.07 지원 완료");
        assertThat(movedCard.path("revision").asLong()).isEqualTo(revision + 1);
        var moved = detail(owner, id);
        assertThat(moved.path("schedule").path("appliedOn").asText()).isEqualTo("2026-12-07");
        for (String field : List.of("deadlineAt", "resultAnnouncementOn", "finalOutcome", "interviews")) {
            assertThat(moved.path("schedule").path(field)).isEqualTo(initial.path("schedule").path(field));
        }
        assertThat(moved.path("scheduleBadge")).isEqualTo(movedCard.path("scheduleBadge"));

        mvc.perform(put("/api/job-applications/{id}", id).with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyName":"기업","postingName":"공고","jobTitle":"직무",
                                 "expectedRevision":%d,"schedule":{"appliedOn":"2000-01-01"}}
                                """.formatted(revision)))
                .andExpect(status().isConflict());
        assertThat(detail(owner, id).path("schedule")).isEqualTo(moved.path("schedule"));

        move(owner, id, "INTERVIEW");
        move(owner, id, "COMPLETED");
        move(owner, id, "PLANNED");
        move(owner, id, "DOCUMENT");
        var roundTrip = detail(owner, id);
        assertThat(roundTrip.path("schedule")).isEqualTo(moved.path("schedule"));
        assertThat(roundTrip.path("revision")).isEqualTo(moved.path("revision"));

        var edited = save(owner, id, roundTrip.path("revision").asLong(), "DOCUMENT",
                "{\"appliedOn\":\"2026-11-11\"}");
        move(owner, id, "PLANNED");
        move(owner, id, "DOCUMENT");
        assertThat(detail(owner, id).path("schedule")).isEqualTo(edited.path("schedule"));

        var cleared = save(owner, id, edited.path("revision").asLong(), "DOCUMENT", "{\"appliedOn\":null}");
        assertThat(cleared.path("scheduleBadge").path("code").asText()).isEqualTo("APPLIED_DATE_MISSING");
        move(owner, id, "DOCUMENT");
        assertThat(detail(owner, id).path("schedule").path("appliedOn").isNull()).isTrue();
        move(owner, id, "PLANNED");
        move(owner, id, "DOCUMENT");
        assertThat(detail(owner, id).path("schedule").path("appliedOn").asText()).isEqualTo("2026-12-07");
    }

    @Test
    void detailMoveUsesSameAutoDateRuleAndAllowsScheduleInputLater() throws Exception {
        User owner = owner();
        long id = create(owner);
        var applied = save(owner, id, 0, "DOCUMENT", "{}");
        assertThat(applied.path("schedule").path("appliedOn").asText()).isEqualTo("2026-12-07");
        assertThat(applied.path("revision").asLong()).isEqualTo(1);
        var interview = save(owner, id, 1, "INTERVIEW", null);
        assertThat(interview.path("scheduleBadge").path("code").asText()).isEqualTo("INTERVIEW_MISSING");
        assertThat(interview.path("scheduleBadge").path("inputSuggested").asBoolean()).isTrue();
        var completed = save(owner, id, 2, "COMPLETED", null);
        assertThat(completed.path("scheduleBadge").path("code").asText()).isEqualTo("RESULT_PENDING");
        assertThat(completed.path("scheduleBadge").path("inputSuggested").asBoolean()).isTrue();
        var explicit = save(owner, id, 3, "DOCUMENT", "{\"appliedOn\":\"2026-11-01\"}");
        assertThat(explicit.path("schedule").path("appliedOn").asText()).isEqualTo("2026-11-01");
        assertThat(explicit.path("revision").asLong()).isEqualTo(4);

        var pendingDate = save(owner, id, 4, "COMPLETED", "{\"resultAnnouncementOn\":\"2026-12-20\"}");
        assertThat(pendingDate.path("scheduleBadge").path("text").asText()).isEqualTo("12.20 결과 발표");
        var passed = save(owner, id, 5, "COMPLETED", "{\"finalOutcome\":\"PASSED\"}");
        assertThat(passed.path("scheduleBadge").path("code").asText()).isEqualTo("PASSED");
        var leave = save(owner, id, 6, "PLANNED", null);
        assertThat(leave.path("scheduleBadge").path("code").asText()).isEqualTo("DEADLINE_MISSING");
        assertThat(leave.path("schedule")).isEqualTo(passed.path("schedule"));
    }

    @Test
    void explicitUndoRestoresPreviousStageAndAppliedDateWithoutDeletingOtherSchedules() throws Exception {
        User owner = owner();
        long id = create(owner);
        var original = save(owner, id, 0, null,
                "{\"deadlineAt\":\"2026-12-20T18:00:00\",\"resultAnnouncementOn\":\"2026-12-30\"}");
        move(owner, id, "DOCUMENT");
        var moved = detail(owner, id);
        var undone = save(owner, id, moved.path("revision").asLong(), "PLANNED", "{\"appliedOn\":null}");
        assertThat(undone.path("stage").asText()).isEqualTo("PLANNED");
        assertThat(undone.path("schedule")).isEqualTo(original.path("schedule"));
        assertThat(undone.path("revision").asLong()).isEqualTo(moved.path("revision").asLong() + 1);
    }

    @Test
    void interviewBadgesUsePersistedIdsAndBatchLoadWithoutPerCardQueries() throws Exception {
        User owner = owner();
        for (int index = 0; index < 12; index++) {
            long id = create(owner);
            var card = applications.findById(id).orElseThrow();
            card.moveTo(JobApplicationStage.INTERVIEW, index);
            var first = JobApplicationInterview.create(card);
            first.update(LocalDate.of(2026, 12, 10), null, "최종");
            var nearest = JobApplicationInterview.create(card);
            nearest.update(LocalDate.of(2026, 12, 7), null, "1차");
            card.replaceInterviews(List.of(first, nearest));
        }
        em.flush();
        em.clear();
        var statistics = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        boolean previouslyEnabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        try {
            var result = board.getBoard(owner, "", JobApplicationSort.MANUAL);
            assertThat(result.columns().get(2).cards()).hasSize(12).allSatisfy(card -> {
                assertThat(card.scheduleBadge().text()).isEqualTo("1차 면접");
                assertThat(card.scheduleBadge().date()).isEqualTo("2026-12-07");
                assertThat(card.scheduleBadge().interviewId()).isPositive();
            });
            assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(4);
        } finally {
            statistics.setStatisticsEnabled(previouslyEnabled);
        }
    }

    @Test
    void sortModesCombineSearchFavoritesAndStageWithoutChangingCountsOrStoredOrder() throws Exception {
        User owner = owner();
        var idsByStage = new java.util.EnumMap<JobApplicationStage, List<Long>>(JobApplicationStage.class);
        var storedOrders = new java.util.HashMap<Long, Integer>();
        for (var stage : JobApplicationStage.values()) {
            long first = sortCard(owner, "다 공고", stage, LocalDate.of(2026, 12, 7), true);
            long second = sortCard(owner, "가 공고", stage, LocalDate.of(2026, 12, 10), true);
            long ordinary = sortCard(owner, "나 공고", stage, LocalDate.of(2026, 12, 8), false);
            idsByStage.put(stage, List.of(first, second, ordinary));
            for (long id : List.of(first, second, ordinary)) {
                storedOrders.put(id, applications.findById(id).orElseThrow().getStageOrder());
            }
        }
        sortCard(owner(), "가 타인", JobApplicationStage.DOCUMENT, LocalDate.of(2026, 12, 7), true);
        long archived = sortCard(owner, "가 보관", JobApplicationStage.DOCUMENT, LocalDate.of(2026, 12, 7), true);
        applications.findById(archived).orElseThrow().archive(LocalDate.of(2026, 12, 1).atStartOfDay());
        long nonMatching = create(owner);
        applications.findById(nonMatching).orElseThrow().setFavorite(true);
        applications.findById(nonMatching).orElseThrow().moveTo(JobApplicationStage.DOCUMENT, 99);
        em.flush();
        em.clear();

        for (var sort : List.of(JobApplicationSort.CREATED_ASC, JobApplicationSort.CREATED_DESC,
                JobApplicationSort.NAME_ASC, JobApplicationSort.SCHEDULE_ASC)) {
            for (var stage : JobApplicationStage.values()) {
                var response = mvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)))
                                .param("sort", sort.name()).param("stage", stage.name())
                                .param("favoritesOnly", "true").param("query", " 나 기업 "))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.result.sort").value(sort.name()))
                        .andReturn();
                var columns = mapper.readTree(response.getResponse().getContentAsString()).path("result").path("columns");
                assertThat(columns.size()).isEqualTo(4);
                for (var columnStage : JobApplicationStage.values()) {
                    var column = columns.get(columnStage.ordinal());
                    assertThat(column.path("stage").asText()).isEqualTo(columnStage.name());
                    assertThat(column.path("count").asInt()).isEqualTo(columnStage == stage ? 2 : 0);
                    assertThat(column.path("cards").size()).isEqualTo(column.path("count").asInt());
                }
                var ids = idsByStage.get(stage);
                var expected = sort == JobApplicationSort.NAME_ASC || sort == JobApplicationSort.CREATED_DESC
                        ? List.of(ids.get(1), ids.get(0)) : List.of(ids.get(0), ids.get(1));
                assertThat(columns.get(stage.ordinal()).path("cards").findValues("jobApplicationId")
                        .stream().map(JsonNode::asLong).toList()).isEqualTo(expected);
            }
            mvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)))
                            .param("sort", sort.name()).param("favoritesOnly", "true").param("query", "나 기업"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.columns[*].count", org.hamcrest.Matchers.contains(2, 2, 2, 2)));
            var withoutFavorites = mvc.perform(get("/api/job-applications/board")
                            .with(user(new UserDetailsImpl(owner))).param("sort", sort.name())
                            .param("stage", "DOCUMENT").param("query", "나 기업"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.columns[*].count", org.hamcrest.Matchers.contains(0, 3, 0, 0)))
                    .andReturn();
            assertThat(mapper.readTree(withoutFavorites.getResponse().getContentAsString()).path("result")
                    .path("columns").get(1).path("cards").findValues("jobApplicationId")
                    .stream().map(JsonNode::asLong).toList()).contains(idsByStage.get(JobApplicationStage.DOCUMENT).get(2));
            mvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)))
                            .param("sort", sort.name()).param("stage", "DOCUMENT")
                            .param("favoritesOnly", "true").param("query", "없는 검색"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.columns[*].count", org.hamcrest.Matchers.contains(0, 0, 0, 0)));
        }
        storedOrders.forEach((id, order) ->
                assertThat(applications.findById(id).orElseThrow().getStageOrder()).isEqualTo(order));
    }

    @Test
    void scheduleSortGroupsFutureThenRecentPastThenMissingAndUsesStageSpecificDates() throws Exception {
        User owner = owner();
        var expected = new java.util.EnumMap<JobApplicationStage, List<Long>>(JobApplicationStage.class);
        for (var stage : JobApplicationStage.values()) {
            long missing = sortCard(owner, "미정", stage, null, false);
            long old = sortCard(owner, "오래된 과거", stage, LocalDate.of(2026, 12, 1), false);
            long recent = sortCard(owner, "최근 과거", stage, LocalDate.of(2026, 12, 6), false);
            long later = sortCard(owner, "미래", stage, LocalDate.of(2026, 12, 10), false);
            long todayFirst = sortCard(owner, "오늘 첫번째", stage, LocalDate.of(2026, 12, 7), false);
            long todaySecond = sortCard(owner, "오늘 두번째", stage, LocalDate.of(2026, 12, 7), false);
            if (stage == JobApplicationStage.INTERVIEW) {
                var card = applications.findById(later).orElseThrow();
                var pastInterview = JobApplicationInterview.create(card);
                pastInterview.update(LocalDate.of(2026, 12, 5), null, "지난 면접");
                card.getInterviews().add(pastInterview);
            }
            expected.put(stage, List.of(todayFirst, todaySecond, later, recent, old, missing));
        }
        em.flush();
        em.clear();
        var response = mvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)))
                        .param("sort", "SCHEDULE_ASC"))
                .andExpect(status().isOk()).andReturn();
        var columns = mapper.readTree(response.getResponse().getContentAsString()).path("result").path("columns");
        for (var stage : JobApplicationStage.values()) {
            assertThat(columns.get(stage.ordinal()).path("cards").findValues("jobApplicationId")
                    .stream().map(JsonNode::asLong).toList()).isEqualTo(expected.get(stage));
        }
        long changedId = expected.get(JobApplicationStage.PLANNED).get(2);
        var current = detail(owner, changedId);
        save(owner, changedId, current.path("revision").asLong(), null,
                "{\"deadlineAt\":\"2026-12-05T18:00:00\"}");
        var refreshed = board.getBoard(owner, "", JobApplicationSort.SCHEDULE_ASC);
        var original = expected.get(JobApplicationStage.PLANNED);
        assertThat(refreshed.columns().getFirst().cards().stream().map(card -> card.jobApplicationId()).toList())
                .containsExactly(original.get(0), original.get(1), original.get(3), changedId,
                        original.get(4), original.get(5));
        assertThat(refreshed.columns().getFirst().cards().get(3).scheduleBadge().date()).isEqualTo("2026-12-05");
    }

    @Test
    void nameSortUsesCompanyForBlankNamesAndDefaultIsCreationOrderInsteadOfManualOrder() throws Exception {
        User owner = owner();
        long first = sortCard(owner, "다 공고", JobApplicationStage.PLANNED, null, false);
        long blank = sortCard(owner, "임시", JobApplicationStage.PLANNED, null, false);
        long named = sortCard(owner, "가 공고", JobApplicationStage.PLANNED, null, false);
        long tied = sortCard(owner, "가 공고", JobApplicationStage.PLANNED, null, false);
        org.springframework.test.util.ReflectionTestUtils.setField(
                applications.findById(blank).orElseThrow(), "postingName", " ");
        applications.findById(first).orElseThrow().moveTo(JobApplicationStage.PLANNED, 9);
        applications.findById(blank).orElseThrow().moveTo(JobApplicationStage.PLANNED, 8);
        applications.findById(named).orElseThrow().moveTo(JobApplicationStage.PLANNED, 0);
        applications.findById(tied).orElseThrow().moveTo(JobApplicationStage.PLANNED, 1);
        em.flush();
        em.clear();
        var namedResult = board.getBoard(owner, "", JobApplicationSort.NAME_ASC);
        assertThat(namedResult.columns().getFirst().cards().stream().map(card -> card.jobApplicationId()).toList())
                .containsExactly(named, tied, blank, first);
        var defaultResult = board.getBoard(owner, "", null);
        assertThat(defaultResult.sort()).isEqualTo(JobApplicationSort.CREATED_ASC);
        assertThat(defaultResult.columns().getFirst().cards().stream().map(card -> card.jobApplicationId()).toList())
                .containsExactly(first, blank, named, tied);
        mvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.sort").value("CREATED_ASC"))
                .andExpect(jsonPath("$.result.columns[0].cards[0].jobApplicationId").value(first));
        assertThat(board.getBoard(owner, "", JobApplicationSort.MANUAL).columns().getFirst().cards()
                .stream().map(card -> card.jobApplicationId()).toList()).containsExactly(named, tied, blank, first);
    }

    @Test
    void periodFiltersCombineWithEveryStageSortSearchAndFavoritesAndKeepAccurateColumnCounts() throws Exception {
        User owner = owner();
        var dates = java.util.Arrays.asList(null, LocalDate.of(2026, 11, 29), LocalDate.of(2026, 11, 30),
                LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 13),
                LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 21));
        var idsByStage = new java.util.EnumMap<JobApplicationStage, List<Long>>(JobApplicationStage.class);
        var orders = new java.util.HashMap<Long, Integer>();
        long ordinary = 0;
        for (var stage : JobApplicationStage.values()) {
            var ids = new java.util.ArrayList<Long>();
            for (int index = 0; index < dates.size(); index++) {
                long id = sortCard(owner, "공고 " + (dates.size() - index), stage, dates.get(index), true);
                ids.add(id);
                var card = applications.findById(id).orElseThrow();
                orders.put(id, card.getStageOrder());
            }
            idsByStage.put(stage, ids);
            var missing = applications.findById(ids.getFirst()).orElseThrow();
            // Other-stage dates must not make a missing current-stage schedule appear scheduled.
            if (stage != JobApplicationStage.PLANNED) {
                missing.setDeadlineAt(LocalDate.of(2026, 12, 7).atStartOfDay());
            }
            if (stage != JobApplicationStage.DOCUMENT) {
                missing.setAppliedOn(LocalDate.of(2026, 12, 7));
            }
            if (stage != JobApplicationStage.COMPLETED) {
                missing.setResultAnnouncementOn(LocalDate.of(2026, 12, 7));
            }
            if (stage == JobApplicationStage.INTERVIEW) {
                var future = applications.findById(ids.get(6)).orElseThrow();
                var past = JobApplicationInterview.create(future);
                past.update(LocalDate.of(2026, 12, 1), null, "지난 면접");
                future.getInterviews().add(past);
            }
            if (stage == JobApplicationStage.COMPLETED) {
                applications.findById(ids.get(6)).orElseThrow().setFinalOutcome(
                        com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationOutcome.PASSED);
            }
            long ordinaryId = sortCard(owner, "일반", stage, LocalDate.of(2026, 12, 7), false);
            if (stage == JobApplicationStage.DOCUMENT) {
                ordinary = ordinaryId;
            }
        }
        sortCard(owner(), "타인", JobApplicationStage.DOCUMENT, LocalDate.of(2026, 12, 7), true);
        long archived = sortCard(owner, "보관", JobApplicationStage.DOCUMENT, LocalDate.of(2026, 12, 7), true);
        applications.findById(archived).orElseThrow().archive(LocalDate.of(2026, 12, 1).atStartOfDay());
        long nonMatching = create(owner);
        applications.findById(nonMatching).orElseThrow().setFavorite(true);
        applications.findById(nonMatching).orElseThrow().moveTo(JobApplicationStage.DOCUMENT, 99);
        applications.findById(nonMatching).orElseThrow().setAppliedOn(LocalDate.of(2026, 12, 7));
        em.flush();
        em.clear();
        var matches = java.util.Map.of(
                "TODAY", List.of(4), "THIS_WEEK", List.of(4, 5),
                "LAST_WEEK", List.of(2, 3), "NEXT_WEEK", List.of(6, 7),
                "CUSTOM", List.of(3, 4, 5, 6), "UNSCHEDULED", List.of(0));
        for (var entry : matches.entrySet()) {
            for (var sort : List.of(JobApplicationSort.CREATED_ASC, JobApplicationSort.CREATED_DESC,
                    JobApplicationSort.NAME_ASC, JobApplicationSort.SCHEDULE_ASC)) {
                for (var stage : JobApplicationStage.values()) {
                    var request = get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)))
                            .param("query", " 나 기업 ").param("favoritesOnly", "true")
                            .param("stage", stage.name()).param("sort", sort.name()).param("period", entry.getKey());
                    if (entry.getKey().equals("CUSTOM")) {
                        request.param("startDate", "2026-12-06").param("endDate", "2026-12-14");
                    }
                    var response = mvc.perform(request).andExpect(status().isOk()).andReturn();
                    var result = mapper.readTree(response.getResponse().getContentAsString()).path("result");
                    assertThat(result.path("sort").asText()).isEqualTo(sort.name());
                    var columns = result.path("columns");
                    assertThat(columns.size()).isEqualTo(4);
                    for (var columnStage : JobApplicationStage.values()) {
                        var column = columns.get(columnStage.ordinal());
                        assertThat(column.path("stage").asText()).isEqualTo(columnStage.name());
                        assertThat(column.path("count").asInt())
                                .isEqualTo(columnStage == stage ? entry.getValue().size() : 0);
                        assertThat(column.path("cards").size()).isEqualTo(column.path("count").asInt());
                    }
                    var indices = new java.util.ArrayList<>(entry.getValue());
                    if (sort == JobApplicationSort.CREATED_DESC || sort == JobApplicationSort.NAME_ASC) {
                        java.util.Collections.reverse(indices);
                    } else if (sort == JobApplicationSort.SCHEDULE_ASC && entry.getKey().equals("LAST_WEEK")) {
                        indices = new java.util.ArrayList<>(List.of(3, 2));
                    } else if (sort == JobApplicationSort.SCHEDULE_ASC && entry.getKey().equals("CUSTOM")) {
                        indices = new java.util.ArrayList<>(List.of(4, 5, 6, 3));
                    }
                    var stageIds = idsByStage.get(stage);
                    assertThat(columns.get(stage.ordinal()).path("cards").findValues("jobApplicationId")
                            .stream().map(JsonNode::asLong).toList())
                            .isEqualTo(indices.stream().map(stageIds::get).toList());
                }
            }
        }
        mvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)))
                        .param("query", "나 기업").param("favoritesOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.columns[*].count", org.hamcrest.Matchers.contains(9, 9, 9, 9)));
        mvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)))
                        .param("query", "나 기업").param("favoritesOnly", "true").param("period", "THIS_WEEK"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.columns[*].count", org.hamcrest.Matchers.contains(2, 2, 2, 2)));
        var withoutFavorite = mvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)))
                        .param("query", "나 기업").param("period", "THIS_WEEK").param("stage", "DOCUMENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.columns[*].count", org.hamcrest.Matchers.contains(0, 3, 0, 0)))
                .andReturn();
        assertThat(mapper.readTree(withoutFavorite.getResponse().getContentAsString()).path("result")
                .path("columns").get(1).path("cards").findValues("jobApplicationId").stream().map(JsonNode::asLong).toList())
                .contains(ordinary);
        orders.forEach((id, order) ->
                assertThat(applications.findById(id).orElseThrow().getStageOrder()).isEqualTo(order));
    }

    @Test
    void customPeriodNormalizesReversedDatesIncludesOneDayAndRejectsInvalidParameters() throws Exception {
        User owner = owner();
        long today = sortCard(owner, "오늘", JobApplicationStage.PLANNED, LocalDate.of(2026, 12, 7), true);
        sortCard(owner, "내일", JobApplicationStage.PLANNED, LocalDate.of(2026, 12, 8), true);
        sortCard(owner, "어제", JobApplicationStage.PLANNED, LocalDate.of(2026, 12, 6), true);
        sortCard(owner, "미정", JobApplicationStage.PLANNED, null, true);
        for (var bounds : List.of(List.of("2026-12-07", "2026-12-07"),
                List.of("2026-12-08", "2026-12-07"))) {
            mvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)))
                            .param("period", "CUSTOM").param("startDate", bounds.get(0)).param("endDate", bounds.get(1)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.columns[0].count").value(bounds.get(0).equals(bounds.get(1)) ? 1 : 2))
                    .andExpect(jsonPath("$.result.columns[0].cards[0].jobApplicationId").value(today));
        }
        mvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)))
                        .param("period", "CUSTOM").param("startDate", "2030-01-01").param("endDate", "2030-01-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.columns[*].count", org.hamcrest.Matchers.contains(0, 0, 0, 0)));
        for (var params : List.of(
                java.util.Map.of("period", "UNKNOWN"),
                java.util.Map.of("period", "CUSTOM"),
                java.util.Map.of("period", "CUSTOM", "startDate", "2026-12-07"),
                java.util.Map.of("period", "CUSTOM", "endDate", "2026-12-07"),
                java.util.Map.of("startDate", "2026-12-07"),
                java.util.Map.of("period", "TODAY", "startDate", "2026-12-07", "endDate", "2026-12-08"),
                java.util.Map.of("period", "CUSTOM", "startDate", "2026-02-30", "endDate", "2026-12-08"))) {
            var request = get("/api/job-applications/board").with(user(new UserDetailsImpl(owner)));
            params.forEach(request::param);
            mvc.perform(request).andExpect(status().isBadRequest());
        }
    }

    @Test
    void homeDeadlinesLimitAfterOwnershipArchiveAndPastFiltersAndSortSameDayByName() throws Exception {
        User owner = owner();
        var today = LocalDate.of(2026, 12, 7);
        long third = deadlineCard(owner, "다 당일", JobApplicationStage.INTERVIEW, today.atStartOfDay());
        long first = deadlineCard(owner, "가 당일", JobApplicationStage.PLANNED, today.atTime(23, 59));
        long second = deadlineCard(owner, "나 당일", JobApplicationStage.DOCUMENT, today.atTime(0, 1));
        long future = deadlineCard(owner, "가 미래", JobApplicationStage.COMPLETED, today.plusDays(1).atStartOfDay());
        deadlineCard(owner, "가 더 늦은 미래", JobApplicationStage.PLANNED, today.plusDays(2).atStartOfDay());
        deadlineCard(owner, "가 미정", JobApplicationStage.PLANNED, null);
        deadlineCard(owner, "가 지난 마감", JobApplicationStage.PLANNED, today.minusDays(1).atTime(23, 59));
        long archived = deadlineCard(owner, "가 보관", JobApplicationStage.PLANNED, today.atStartOfDay());
        applications.findById(archived).orElseThrow().archive(today.atStartOfDay());
        deadlineCard(owner(), "가 타인", JobApplicationStage.PLANNED, today.atStartOfDay());
        var before = applications.findById(first).orElseThrow();
        int order = before.getStageOrder();
        long revision = before.getContentRevision();
        var result = homeDeadlines(owner);
        assertThat(result.size()).isEqualTo(4);
        assertThat(result.findValues("jobApplicationId").stream().map(JsonNode::asLong).toList())
                .containsExactly(first, second, third, future);
        assertThat(result.get(0).path("companyName").asText()).isEqualTo("나 기업");
        assertThat(result.get(0).path("postingName").asText()).isEqualTo("가 당일");
        assertThat(result.get(0).path("jobTitle").asText()).isEqualTo("개발자");
        assertThat(result.get(1).path("stage").asText()).isEqualTo("DOCUMENT");
        assertThat(result.get(1).path("deadlineBadge").path("code").asText()).isEqualTo("DEADLINE_TODAY");
        assertThat(result.get(2).path("deadlineBadge").path("text").asText()).isEqualTo("D-Day");
        assertThat(result.get(3).path("deadlineBadge").path("text").asText()).isEqualTo("D-1");
        assertThat(applications.findById(first).orElseThrow().getStageOrder()).isEqualTo(order);
        assertThat(applications.findById(first).orElseThrow().getContentRevision()).isEqualTo(revision);
    }

    @Test
    void homeDeadlinesFillRemainingSlotsWithUnscheduledCardsAndReflectSavedDeadlineChanges() throws Exception {
        User owner = owner();
        var today = LocalDate.of(2026, 12, 7);
        long missingThird = deadlineCard(owner, "다 미정", JobApplicationStage.PLANNED, null);
        long missingFirst = deadlineCard(owner, "가 미정", JobApplicationStage.DOCUMENT, null);
        long missingSecond = deadlineCard(owner, "나 미정", JobApplicationStage.INTERVIEW, null);
        long later = deadlineCard(owner, "하 예정", JobApplicationStage.PLANNED, today.plusDays(2).atStartOfDay());
        long sooner = deadlineCard(owner, "하 당일", JobApplicationStage.PLANNED, today.atStartOfDay());
        var result = homeDeadlines(owner);
        assertThat(result.findValues("jobApplicationId").stream().map(JsonNode::asLong).toList())
                .containsExactly(sooner, later, missingFirst, missingSecond);
        assertThat(result.get(2).path("deadlineAt").isNull()).isTrue();
        assertThat(result.get(2).path("deadlineBadge").path("code").asText()).isEqualTo("DEADLINE_MISSING");
        var current = detail(owner, missingThird);
        save(owner, missingThird, current.path("revision").asLong(), null,
                "{\"deadlineAt\":\"2026-12-08T18:00:00\"}");
        assertThat(homeDeadlines(owner).findValues("jobApplicationId").stream().map(JsonNode::asLong).toList())
                .containsExactly(sooner, missingThird, later, missingFirst);
    }

    @Test
    void homeDeadlinesUseCompanyFallbackAndStableIdForTiedNamesWithoutSchedules() throws Exception {
        User owner = owner();
        long last = deadlineCard(owner, "다 공고", JobApplicationStage.PLANNED, null);
        long blank = deadlineCard(owner, "임시", JobApplicationStage.PLANNED, null);
        org.springframework.test.util.ReflectionTestUtils.setField(
                applications.findById(blank).orElseThrow(), "postingName", " ");
        long first = deadlineCard(owner, "가 공고", JobApplicationStage.PLANNED, null);
        long tied = deadlineCard(owner, "가 공고", JobApplicationStage.PLANNED, null);
        deadlineCard(owner, "라 공고", JobApplicationStage.PLANNED, null);
        var result = homeDeadlines(owner);
        assertThat(result.findValues("jobApplicationId").stream().map(JsonNode::asLong).toList())
                .containsExactly(first, tied, blank, last);
        assertThat(result.get(2).path("postingName").asText()).isEqualTo("나 기업");
    }

    @Test
    void homeDeadlinesReturnEmptyArrayForNoEligibleCardsAndRequireAuthentication() throws Exception {
        User owner = owner();
        assertThat(homeDeadlines(owner).isEmpty()).isTrue();
        deadlineCard(owner, "지난 마감", JobApplicationStage.PLANNED, LocalDate.of(2026, 12, 6).atTime(23, 59));
        long archived = deadlineCard(owner, "보관", JobApplicationStage.PLANNED, null);
        applications.findById(archived).orElseThrow().archive(LocalDate.of(2026, 12, 7).atStartOfDay());
        deadlineCard(owner(), "타인", JobApplicationStage.PLANNED, LocalDate.of(2026, 12, 7).atStartOfDay());
        assertThat(homeDeadlines(owner).isEmpty()).isTrue();
        mvc.perform(get("/api/job-applications/upcoming-deadlines")).andExpect(status().isUnauthorized());
    }

    private long deadlineCard(User owner, String title, JobApplicationStage stage, java.time.LocalDateTime deadline)
            throws Exception {
        long id = sortCard(owner, title, stage, null, false);
        applications.findById(id).orElseThrow().setDeadlineAt(deadline);
        return id;
    }

    private JsonNode homeDeadlines(User owner) throws Exception {
        em.flush();
        em.clear();
        var response = mvc.perform(get("/api/job-applications/upcoming-deadlines")
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.isSuccess").value(true)).andReturn();
        var result = mapper.readTree(response.getResponse().getContentAsString()).path("result");
        assertThat(result.isArray()).isTrue();
        return result;
    }

    private long sortCard(User owner, String title, JobApplicationStage stage, LocalDate date, boolean favorite)
            throws Exception {
        var body = mapper.createObjectNode().put("companyName", "나 기업")
                .put("postingName", title).put("jobTitle", "개발자");
        var response = mvc.perform(post("/api/job-applications").with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        long id = mapper.readTree(response.getResponse().getContentAsString()).path("result").path("jobApplicationId").asLong();
        var card = applications.findById(id).orElseThrow();
        card.moveTo(stage, Math.toIntExact(id));
        card.setFavorite(favorite);
        switch (stage) {
            case PLANNED -> card.setDeadlineAt(date == null ? null : date.atStartOfDay());
            case DOCUMENT -> card.setAppliedOn(date);
            case COMPLETED -> card.setResultAnnouncementOn(date);
            case INTERVIEW -> {
                if (date != null) {
                    var interview = JobApplicationInterview.create(card);
                    interview.update(date, null, "1차");
                    card.getInterviews().add(interview);
                }
            }
        }
        return id;
    }

    private User owner() {
        return users.save(User.signup("일정 사용자", "schedule-" + UUID.randomUUID() + "@example.com", "encoded"));
    }

    private long create(User owner) throws Exception {
        var result = mvc.perform(post("/api/job-applications").with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyName\":\"기업\",\"postingName\":\"공고\",\"jobTitle\":\"직무\"}"))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).path("result").path("jobApplicationId").asLong();
    }

    private JsonNode save(User owner, long id, long revision, String stage, String schedule) throws Exception {
        var body = mapper.createObjectNode().put("companyName", "기업").put("postingName", "공고")
                .put("jobTitle", "직무").put("expectedRevision", revision);
        if (stage != null) {
            body.put("stage", stage);
        }
        if (schedule != null) {
            body.set("schedule", mapper.readTree(schedule));
        }
        var response = mvc.perform(put("/api/job-applications/{id}", id).with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        var saved = mapper.readTree(response.getResponse().getContentAsString()).path("result");
        var found = detail(owner, id);
        assertThat(saved.path("scheduleBadge")).isEqualTo(found.path("scheduleBadge"));
        assertThat(saved.path("revision")).isEqualTo(found.path("revision"));
        return found;
    }

    private JsonNode move(User owner, long id, String stage) throws Exception {
        var response = mvc.perform(patch("/api/job-applications/{id}/position", id)
                        .with(user(new UserDetailsImpl(owner))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStage\":\"%s\",\"targetIndex\":0}".formatted(stage)))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(response.getResponse().getContentAsString()).path("result");
    }

    private JsonNode detail(User owner, long id) throws Exception {
        em.flush();
        em.clear();
        var result = mvc.perform(get("/api/job-applications/{id}", id).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).path("result");
    }
}
