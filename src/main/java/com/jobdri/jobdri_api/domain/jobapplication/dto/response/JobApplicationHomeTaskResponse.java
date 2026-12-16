package com.jobdri.jobdri_api.domain.jobapplication.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.Instant;
import java.time.LocalDate;

public record JobApplicationHomeTaskResponse(
        Long taskId,
        Long jobApplicationId,
        String postingName,
        String companyName,
        String title,
        LocalDate dueDate,
        Long completedChecklistCount,
        Long totalChecklistCount,
        boolean completed,
        @JsonIgnore Instant completedAt
) {
    public String postingName() {
        return postingName == null || postingName.isBlank() ? companyName : postingName;
    }

    /** Preserve the original posting name for the unbounded list. */
    public JobApplicationIncompleteTaskResponse toIncomplete() {
        return new JobApplicationIncompleteTaskResponse(taskId, jobApplicationId, postingName, companyName,
                title, dueDate, completedChecklistCount, totalChecklistCount);
    }
}
