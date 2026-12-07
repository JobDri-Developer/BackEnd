package com.jobdri.jobdri_api.domain.jobapplication.dto.response;

import java.time.LocalDate;
import java.time.LocalTime;

public record JobApplicationScheduleBadgeResponse(
        Code code,
        String text,
        LocalDate date,
        LocalTime time,
        Long interviewId,
        LocalDate tooltipDate,
        boolean inputSuggested
) {
    public enum Code {
        DEADLINE_UPCOMING, DEADLINE_TODAY, DEADLINE_PASSED, DEADLINE_MISSING,
        APPLIED, APPLIED_DATE_MISSING, INTERVIEW, INTERVIEW_MISSING,
        RESULT_ANNOUNCEMENT, RESULT_PENDING, PASSED, REJECTED
    }
}
