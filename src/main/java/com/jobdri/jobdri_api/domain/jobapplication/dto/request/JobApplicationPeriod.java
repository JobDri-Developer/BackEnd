package com.jobdri.jobdri_api.domain.jobapplication.dto.request;

import com.jobdri.jobdri_api.global.apiPayload.code.GeneralErrorCode;
import com.jobdri.jobdri_api.global.apiPayload.exception.GeneralException;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Objects;
import java.util.function.Predicate;

public enum JobApplicationPeriod {
    TODAY, THIS_WEEK, LAST_WEEK, NEXT_WEEK, CUSTOM, UNSCHEDULED;

    public Predicate<LocalDate> filter(LocalDate today, LocalDate startDate, LocalDate endDate) {
        if (this != CUSTOM && (startDate != null || endDate != null)) {
            throw new GeneralException(GeneralErrorCode.INVALID_PARAMETER,
                    "직접 선택 기간에서만 startDate와 endDate를 사용할 수 있습니다.");
        }
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return switch (this) {
            case TODAY -> between(today, today);
            case THIS_WEEK -> between(monday, monday.plusDays(6));
            case LAST_WEEK -> between(monday.minusWeeks(1), monday.minusDays(1));
            case NEXT_WEEK -> between(monday.plusWeeks(1), monday.plusDays(13));
            case UNSCHEDULED -> Objects::isNull;
            case CUSTOM -> {
                if (startDate == null || endDate == null) {
                    throw new GeneralException(GeneralErrorCode.INVALID_PARAMETER,
                            "직접 선택 기간에는 startDate와 endDate가 모두 필요합니다.");
                }
                yield startDate.isAfter(endDate) ? between(endDate, startDate) : between(startDate, endDate);
            }
        };
    }

    private static Predicate<LocalDate> between(LocalDate startDate, LocalDate endDate) {
        return date -> date != null && !date.isBefore(startDate) && !date.isAfter(endDate);
    }
}
