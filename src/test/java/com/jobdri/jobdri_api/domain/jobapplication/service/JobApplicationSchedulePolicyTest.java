package com.jobdri.jobdri_api.domain.jobapplication.service;

import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationScheduleBadgeResponse.Code;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplication;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationInterview;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationOutcome;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationStage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JobApplicationSchedulePolicyTest {
    private final JobApplicationSchedulePolicy policy = new JobApplicationSchedulePolicy(
            Clock.fixed(Instant.parse("2026-12-06T15:01:00Z"), ZoneOffset.UTC));
    private final LocalDate today = LocalDate.of(2026, 12, 7);

    @Test
    void usesSeoulDateAndOnlyInitializesOnEnteringDocumentWithMissingDate() {
        assertThat(policy.today()).isEqualTo(today);
        var card = card(JobApplicationStage.PLANNED);
        assertThat(policy.initializeAppliedOn(card, JobApplicationStage.DOCUMENT)).isTrue();
        assertThat(card.getAppliedOn()).isEqualTo(today);
        assertThat(policy.initializeAppliedOn(card, JobApplicationStage.DOCUMENT)).isFalse();
        card.setAppliedOn(LocalDate.of(2026, 11, 1));
        assertThat(policy.initializeAppliedOn(card, JobApplicationStage.DOCUMENT)).isFalse();
        assertThat(card.getAppliedOn()).isEqualTo("2026-11-01");
        card.setAppliedOn(null);
        card.moveTo(JobApplicationStage.DOCUMENT, 0);
        assertThat(policy.initializeAppliedOn(card, JobApplicationStage.DOCUMENT)).isFalse();
        assertThat(policy.initializeAppliedOn(card, JobApplicationStage.INTERVIEW)).isFalse();
        assertThat(card.getAppliedOn()).isNull();
    }

    @ParameterizedTest
    @CsvSource({
            ", DEADLINE_MISSING, 기한 미정",
            "2026-12-06, DEADLINE_PASSED, 마감 지남",
            "2026-12-07, DEADLINE_TODAY, D-Day",
            "2026-12-10, DEADLINE_UPCOMING, D-3"
    })
    void deadlineBadgeUsesDateInsteadOfTimeAndNeverChangesStage(String date, Code code, String text) {
        var card = card(JobApplicationStage.PLANNED);
        if (date != null) {
            card.setDeadlineAt(LocalDate.parse(date).atStartOfDay());
        }
        var badge = policy.badge(card, today);
        assertThat(badge.code()).isEqualTo(code);
        assertThat(badge.text()).isEqualTo(text);
        assertThat(badge.inputSuggested()).isFalse();
        assertThat(badge.tooltipDate()).isEqualTo(date == null ? null : LocalDate.parse(date));
        assertThat(card.getStage()).isEqualTo(JobApplicationStage.PLANNED);
    }

    @ParameterizedTest
    @CsvSource({
            ", 지원 완료, false",
            "2026-12-01, 12.01 지원 완료, false",
            "2025-12-08, 12.08 지원 완료, false",
            "2025-12-07, 작년 지원 완료, true",
            "2024-12-07, 2년 전 지원 완료, true"
    })
    void appliedDateUsesFullYearBoundary(String date, String text, boolean tooltip) {
        var card = card(JobApplicationStage.DOCUMENT);
        card.setAppliedOn(date == null ? null : LocalDate.parse(date));
        var badge = policy.badge(card, today);
        assertThat(badge.text()).isEqualTo(text);
        assertThat(badge.code()).isEqualTo(date == null ? Code.APPLIED_DATE_MISSING : Code.APPLIED);
        assertThat(badge.tooltipDate() != null).isEqualTo(tooltip);
    }

    @Test
    void selectsTodayFirstThenNearestFutureAndFinallyLatestPastWithStableIdTieBreak() {
        var card = card(JobApplicationStage.INTERVIEW);
        var yesterday = interview(card, 9, today.minusDays(1), "이전");
        var tomorrow = interview(card, 8, today.plusDays(1), "최종");
        var sameDayHigherId = interview(card, 7, today, "2차");
        var sameDayLowerId = interview(card, 3, today, "1차");
        sameDayLowerId.update(today, LocalTime.of(0, 1), "1차");
        card.replaceInterviews(List.of(tomorrow, yesterday, sameDayHigherId, sameDayLowerId));
        var badge = policy.badge(card, today);
        assertThat(badge.interviewId()).isEqualTo(3);
        assertThat(badge.text()).isEqualTo("1차 면접");
        assertThat(badge.date()).isEqualTo(today);
        assertThat(badge.time()).isEqualTo(LocalTime.of(0, 1));
        assertThat(badge.tooltipDate()).isEqualTo(today);

        card.replaceInterviews(List.of(tomorrow, yesterday));
        assertThat(policy.badge(card, today).interviewId()).isEqualTo(8);
        card.replaceInterviews(List.of(yesterday, interview(card, 4, today.minusDays(3), "지난 면접")));
        assertThat(policy.badge(card, today).interviewId()).isEqualTo(9);
        assertThat(card.getStage()).isEqualTo(JobApplicationStage.INTERVIEW);

        yesterday.update(yesterday.getInterviewOn(), null, null);
        assertThat(policy.badge(card, today).text()).isEqualTo("면접");
        card.replaceInterviews(List.of());
        assertThat(policy.badge(card, today).code()).isEqualTo(Code.INTERVIEW_MISSING);
        assertThat(policy.badge(card, today).inputSuggested()).isTrue();
    }

    @Test
    void outcomeIsVisibleOnlyInCompletedStageAndAnnouncementDateIsRetained() {
        var card = card(JobApplicationStage.COMPLETED);
        assertThat(policy.badge(card, today).code()).isEqualTo(Code.RESULT_PENDING);
        assertThat(policy.badge(card, today).inputSuggested()).isTrue();
        var date = today.plusDays(10);
        card.setResultAnnouncementOn(date);
        assertThat(policy.badge(card, today).text()).isEqualTo("12.17 결과 발표");
        assertThat(policy.badge(card, today).inputSuggested()).isFalse();
        card.setFinalOutcome(JobApplicationOutcome.PASSED);
        assertThat(policy.badge(card, today).text()).isEqualTo("최종 합격");
        card.setFinalOutcome(JobApplicationOutcome.REJECTED);
        assertThat(policy.badge(card, today).text()).isEqualTo("불합격");
        assertThat(card.getResultAnnouncementOn()).isEqualTo(date);
        card.moveTo(JobApplicationStage.PLANNED, 0);
        assertThat(policy.badge(card, today).code()).isEqualTo(Code.DEADLINE_MISSING);
        assertThat(card.getFinalOutcome()).isEqualTo(JobApplicationOutcome.REJECTED);
        assertThat(card.getResultAnnouncementOn()).isEqualTo(date);
        card.moveTo(JobApplicationStage.COMPLETED, 0);
        card.setFinalOutcome(JobApplicationOutcome.PENDING);
        card.setResultAnnouncementOn(today.minusYears(1));
        assertThat(policy.badge(card, today).text()).isEqualTo("작년 결과 발표");
        assertThat(policy.badge(card, today).tooltipDate()).isEqualTo(today.minusYears(1));
    }

    private JobApplication card(JobApplicationStage stage) {
        return JobApplication.create(null, null, null, "기업", "공고", "직무",
                null, null, null, null, List.of(), null, stage, 0, null, null);
    }

    private JobApplicationInterview interview(JobApplication card, long id, LocalDate date, String label) {
        var interview = JobApplicationInterview.create(card);
        interview.update(date, null, label);
        ReflectionTestUtils.setField(interview, "id", id);
        return interview;
    }
}
