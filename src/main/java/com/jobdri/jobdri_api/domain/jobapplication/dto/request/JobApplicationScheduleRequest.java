package com.jobdri.jobdri_api.domain.jobapplication.dto.request;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationOutcome;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Getter
public class JobApplicationScheduleRequest {
    @Schema(description = "서울 기준 마감 일시. 생략은 보존, null은 삭제")
    private LocalDateTime deadlineAt;
    @Schema(description = "지원 완료일. 생략은 보존, null은 삭제")
    private LocalDate appliedOn;
    @Schema(description = "결과 발표일. 생략은 보존, null은 삭제")
    private LocalDate resultAnnouncementOn;
    @Schema(description = "기본 PENDING. 생략은 보존, null은 PENDING으로 초기화")
    private JobApplicationOutcome finalOutcome;
    @Schema(description = "생략은 보존, 배열은 전체 교체, null 또는 빈 배열은 전체 삭제. 기존 행 수정에는 interviewId 전달")
    @Valid
    private List<@NotNull @Valid JobApplicationInterviewRequest> interviews;

    @Getter(lombok.AccessLevel.NONE)
    private final Set<String> suppliedFields = new HashSet<>();

    @Schema(hidden = true)
    public boolean hasField(String field) {
        return suppliedFields.contains(field);
    }

    @JsonSetter
    public void setDeadlineAt(LocalDateTime deadlineAt) {
        suppliedFields.add("deadlineAt");
        this.deadlineAt = deadlineAt;
    }

    @JsonSetter
    public void setAppliedOn(LocalDate appliedOn) {
        suppliedFields.add("appliedOn");
        this.appliedOn = appliedOn;
    }

    @JsonSetter
    public void setResultAnnouncementOn(LocalDate resultAnnouncementOn) {
        suppliedFields.add("resultAnnouncementOn");
        this.resultAnnouncementOn = resultAnnouncementOn;
    }

    @JsonSetter
    public void setFinalOutcome(JobApplicationOutcome finalOutcome) {
        suppliedFields.add("finalOutcome");
        this.finalOutcome = finalOutcome;
    }

    @JsonSetter
    public void setInterviews(List<JobApplicationInterviewRequest> interviews) {
        suppliedFields.add("interviews");
        this.interviews = interviews;
    }
}
