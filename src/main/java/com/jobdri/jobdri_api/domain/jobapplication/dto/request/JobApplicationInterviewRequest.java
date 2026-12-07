package com.jobdri.jobdri_api.domain.jobapplication.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;

public record JobApplicationInterviewRequest(
        @Positive Long interviewId,
        @NotNull LocalDate interviewOn,
        LocalTime interviewTime,
        @Size(max = 100) String roundLabel
) {}
