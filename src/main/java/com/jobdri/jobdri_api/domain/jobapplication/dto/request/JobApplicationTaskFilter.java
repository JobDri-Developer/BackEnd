package com.jobdri.jobdri_api.domain.jobapplication.dto.request;

import java.time.LocalDate;

public enum JobApplicationTaskFilter {
    ALL, TODAY, UPCOMING, COMPLETED;

    /** Groups overdue tasks with today and undated tasks with upcoming work. */
    public boolean matches(boolean completed, LocalDate dueDate, LocalDate today) {
        return switch (this) {
            case ALL -> true;
            case TODAY -> !completed && dueDate != null && !dueDate.isAfter(today);
            case UPCOMING -> !completed && (dueDate == null || dueDate.isAfter(today));
            case COMPLETED -> completed;
        };
    }
}
