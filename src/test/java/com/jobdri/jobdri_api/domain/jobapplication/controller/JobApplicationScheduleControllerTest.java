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
