package com.jobdri.jobdri_api.domain.jobapplication.dto.response;

import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationStage;

import java.time.LocalDateTime;

public record JobApplicationDeadlineResponse(
        Long jobApplicationId,
        String companyName,
        String postingName,
        String jobTitle,
        JobApplicationStage stage,
        LocalDateTime deadlineAt,
        JobApplicationScheduleBadgeResponse deadlineBadge
) {}
