package com.jobdri.jobdri_api.domain.jobapplication.dto.request;

import com.jobdri.jobdri_api.global.apiPayload.exception.GeneralException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobApplicationPeriodTest {
    @ParameterizedTest
    @CsvSource({
            "TODAY,2026-12-07,2026-12-07,2026-12-07",
            "THIS_WEEK,2026-12-07,2026-12-07,2026-12-13",
            "LAST_WEEK,2026-12-07,2026-11-30,2026-12-06",
            "NEXT_WEEK,2026-12-07,2026-12-14,2026-12-20",
            "THIS_WEEK,2026-12-13,2026-12-07,2026-12-13",
            "THIS_WEEK,2027-01-01,2026-12-28,2027-01-03",
            "LAST_WEEK,2027-01-01,2026-12-21,2026-12-27",
            "NEXT_WEEK,2026-12-31,2027-01-04,2027-01-10",
            "TODAY,2024-02-29,2024-02-29,2024-02-29"
    })
    void includesBothBoundariesAndUsesMondayAcrossMonthsAndYears(
            JobApplicationPeriod period, LocalDate today, LocalDate start, LocalDate end) {
        var predicate = period.filter(today, null, null);
        assertThat(predicate.test(start)).isTrue();
        assertThat(predicate.test(end)).isTrue();
        assertThat(predicate.test(start.minusDays(1))).isFalse();
        assertThat(predicate.test(end.plusDays(1))).isFalse();
        assertThat(predicate.test(null)).isFalse();
    }

    @Test
    void customRangeAcceptsReversedDatesAndOneDayWhileUnscheduledOnlyMatchesNull() {
        var today = LocalDate.of(2026, 12, 7);
        var reversed = JobApplicationPeriod.CUSTOM.filter(today, today.plusDays(2), today);
        assertThat(reversed.test(today)).isTrue();
        assertThat(reversed.test(today.plusDays(1))).isTrue();
        assertThat(reversed.test(today.plusDays(2))).isTrue();
        assertThat(reversed.test(today.minusDays(1))).isFalse();
        assertThat(reversed.test(today.plusDays(3))).isFalse();
        var oneDay = JobApplicationPeriod.CUSTOM.filter(today, today, today);
        assertThat(oneDay.test(today)).isTrue();
        assertThat(oneDay.test(today.minusDays(1))).isFalse();
        assertThat(oneDay.test(today.plusDays(1))).isFalse();
        assertThat(JobApplicationPeriod.UNSCHEDULED.filter(today, null, null).test(null)).isTrue();
        assertThat(JobApplicationPeriod.UNSCHEDULED.filter(today, null, null).test(today)).isFalse();
    }

    @Test
    void rejectsIncompleteOrMisplacedCustomDates() {
        var today = LocalDate.of(2026, 12, 7);
        assertThatThrownBy(() -> JobApplicationPeriod.CUSTOM.filter(today, null, today))
                .isInstanceOf(GeneralException.class);
        assertThatThrownBy(() -> JobApplicationPeriod.CUSTOM.filter(today, today, null))
                .isInstanceOf(GeneralException.class);
        assertThatThrownBy(() -> JobApplicationPeriod.TODAY.filter(today, today, today))
                .isInstanceOf(GeneralException.class);
    }
}
