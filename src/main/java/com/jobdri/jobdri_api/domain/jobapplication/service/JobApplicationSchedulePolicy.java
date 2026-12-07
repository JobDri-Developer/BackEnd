package com.jobdri.jobdri_api.domain.jobapplication.service;

import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationScheduleBadgeResponse;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationScheduleBadgeResponse.Code;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplication;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationInterview;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationOutcome;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationStage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;

@Component
@RequiredArgsConstructor
public class JobApplicationSchedulePolicy {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM.dd");
    private final Clock clock;

    public LocalDate today() {
        return LocalDate.now(clock.withZone(SEOUL));
    }

    public boolean initializeAppliedOn(JobApplication application, JobApplicationStage target) {
        if (application.getStage() == target || target != JobApplicationStage.DOCUMENT
                || application.getAppliedOn() != null) {
            return false;
        }
        application.setAppliedOn(today());
        return true;
    }

    public JobApplicationScheduleBadgeResponse badge(JobApplication application, LocalDate today) {
        return switch (application.getStage()) {
            case PLANNED -> deadlineBadge(application.getDeadlineAt(), today);
            case DOCUMENT -> dated(Code.APPLIED, Code.APPLIED_DATE_MISSING,
                    application.getAppliedOn(), today, "지원 완료", false);
            case INTERVIEW -> interview(application, today);
            case COMPLETED -> result(application, today);
        };
    }

    public JobApplicationScheduleBadgeResponse deadlineBadge(LocalDateTime deadlineAt, LocalDate today) {
        if (deadlineAt == null) {
            return new JobApplicationScheduleBadgeResponse(Code.DEADLINE_MISSING, "기한 미정",
                    null, null, null, null, false);
        }
        LocalDate date = deadlineAt.toLocalDate();
        long days = ChronoUnit.DAYS.between(today, date);
        Code code = days < 0 ? Code.DEADLINE_PASSED : days == 0 ? Code.DEADLINE_TODAY : Code.DEADLINE_UPCOMING;
        String text = days < 0 ? "마감 지남" : days == 0 ? "D-Day" : "D-" + days;
        return new JobApplicationScheduleBadgeResponse(code, text, date, null, null, date, false);
    }

    private JobApplicationScheduleBadgeResponse interview(JobApplication application, LocalDate today) {
        Comparator<JobApplicationInterview> ascending = Comparator.comparing(JobApplicationInterview::getInterviewOn)
                .thenComparing(JobApplicationInterview::getId, Comparator.nullsLast(Comparator.naturalOrder()));
        JobApplicationInterview selected = application.getInterviews().stream()
                .filter(item -> !item.getInterviewOn().isBefore(today))
                .min(ascending)
                .orElseGet(() -> application.getInterviews().stream()
                        .min(Comparator.comparing(JobApplicationInterview::getInterviewOn).reversed()
                                .thenComparing(JobApplicationInterview::getId,
                                        Comparator.nullsLast(Comparator.naturalOrder())))
                        .orElse(null));
        if (selected == null) {
            return new JobApplicationScheduleBadgeResponse(Code.INTERVIEW_MISSING, "일정 미정",
                    null, null, null, null, true);
        }
        String label = selected.getRoundLabel();
        String text = label == null || label.isBlank() ? "면접" : label + " 면접";
        return new JobApplicationScheduleBadgeResponse(Code.INTERVIEW, text, selected.getInterviewOn(),
                selected.getInterviewTime(), selected.getId(), selected.getInterviewOn(), false);
    }

    private JobApplicationScheduleBadgeResponse result(JobApplication application, LocalDate today) {
        if (application.getFinalOutcome() == JobApplicationOutcome.PASSED) {
            return new JobApplicationScheduleBadgeResponse(Code.PASSED, "최종 합격",
                    application.getResultAnnouncementOn(), null, null, null, false);
        }
        if (application.getFinalOutcome() == JobApplicationOutcome.REJECTED) {
            return new JobApplicationScheduleBadgeResponse(Code.REJECTED, "불합격",
                    application.getResultAnnouncementOn(), null, null, null, false);
        }
        return dated(Code.RESULT_ANNOUNCEMENT, Code.RESULT_PENDING, application.getResultAnnouncementOn(),
                today, "결과 발표", true);
    }

    private JobApplicationScheduleBadgeResponse dated(Code present, Code missing, LocalDate date,
                                                       LocalDate today, String suffix, boolean suggestInput) {
        if (date == null) {
            String text = missing == Code.RESULT_PENDING ? "결과 대기" : suffix;
            return new JobApplicationScheduleBadgeResponse(missing, text, null, null, null, null, suggestInput);
        }
        long years = ChronoUnit.YEARS.between(date, today);
        String prefix = years >= 2 ? years + "년 전" : years == 1 ? "작년" : date.format(MONTH_DAY);
        return new JobApplicationScheduleBadgeResponse(present, prefix + " " + suffix,
                date, null, null, years >= 1 ? date : null, false);
    }
}
