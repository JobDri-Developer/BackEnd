package com.jobdri.jobdri_api.domain.jobapplication.dto.request;

import com.jobdri.jobdri_api.domain.company.entity.CompanySize;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationStage;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.media.Schema;
import org.hibernate.validator.constraints.URL;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record JobApplicationDetailUpdateRequest(
        @Schema(deprecated = true, description = "expectedRevision으로 대체. expectedRevision이 없을 때만 사용합니다.")
        LocalDateTime lastKnownUpdatedAt,

        @NotBlank(message = "회사명은 필수입니다.")
        @Size(max = 255, message = "회사명은 최대 255자까지 입력할 수 있습니다.")
        String companyName,

        @NotBlank(message = "공고명은 필수입니다.")
        @Size(max = 255, message = "공고명은 최대 255자까지 입력할 수 있습니다.")
        String postingName,

        @NotBlank(message = "직무명은 필수입니다.")
        @Size(max = 255, message = "직무명은 최대 255자까지 입력할 수 있습니다.")
        String jobTitle,

        CompanySize companySize,
        Long detailClassificationId,

        @Size(max = 4000, message = "주요 업무는 최대 4000자까지 입력할 수 있습니다.")
        String task,

        @Size(max = 4000, message = "자격 요건은 최대 4000자까지 입력할 수 있습니다.")
        String requirement,

        @Size(max = 4000, message = "우대 사항은 최대 4000자까지 입력할 수 있습니다.")
        String preferred,

        @Size(max = 20, message = "기술 태그는 최대 20개까지 입력할 수 있습니다.")
        List<@NotBlank(message = "기술 태그는 비어 있을 수 없습니다.") @Size(max = 50, message = "기술 태그는 각각 최대 50자까지 입력할 수 있습니다.") String> requiredSkills,

        LocalDateTime deadlineAt,

        @Size(max = 100, message = "진행 라벨은 최대 100자까지 입력할 수 있습니다.")
        String currentLabel,
        LocalDateTime currentAt,

        @Size(max = 10000, message = "메모는 최대 10000자까지 입력할 수 있습니다.")
        String memo,

        @DecimalMin(value = "0", message = "학점은 0 이상이어야 합니다.")
        @Digits(integer = 3, fraction = 3, message = "학점은 정수 3자리, 소수 3자리까지 입력할 수 있습니다.")
        BigDecimal gpa,

        @DecimalMin(value = "0", message = "학점 만점은 0 이상이어야 합니다.")
        @Digits(integer = 3, fraction = 3, message = "학점 만점은 정수 3자리, 소수 3자리까지 입력할 수 있습니다.")
        BigDecimal maxGpa,

        @Size(max = 100, message = "체크리스트는 최대 100개까지 입력할 수 있습니다.")
        List<@Valid JobApplicationChecklistItemRequest> checklistItems,

        List<@Valid JobApplicationMetricRequest> metrics,

        @Size(max = 20, message = "자기소개서는 최대 20개까지 입력할 수 있습니다.")
        List<@Valid JobApplicationEssayRequest> essays,
        @URL(regexp = "(?i)^https?://.+$")
        @Size(max = 2048) String postingUrl,

        @Schema(description = "상세 조회 응답의 revision. 서버 값과 다르면 409를 반환합니다.")
        Long expectedRevision,

        @Schema(description = "바꿀 단계. 현재 단계와 다르면 도착 열의 마지막으로 옮깁니다. 생략하면 단계를 유지합니다.")
        JobApplicationStage stage,

        @Valid JobApplicationScheduleRequest schedule
) {
    public JobApplicationDetailUpdateRequest(LocalDateTime lastKnownUpdatedAt, String companyName,
            String postingName, String jobTitle, CompanySize companySize, Long detailClassificationId,
            String task, String requirement, String preferred, List<String> requiredSkills,
            LocalDateTime deadlineAt, String currentLabel, LocalDateTime currentAt, String memo,
            BigDecimal gpa, BigDecimal maxGpa, List<JobApplicationChecklistItemRequest> checklistItems,
            List<JobApplicationMetricRequest> metrics, List<JobApplicationEssayRequest> essays,
            String postingUrl, Long expectedRevision, JobApplicationStage stage) {
        this(lastKnownUpdatedAt, companyName, postingName, jobTitle, companySize, detailClassificationId,
                task, requirement, preferred, requiredSkills, deadlineAt, currentLabel, currentAt, memo,
                gpa, maxGpa, checklistItems, metrics, essays, postingUrl, expectedRevision, stage, null);
    }

    public JobApplicationDetailUpdateRequest(LocalDateTime lastKnownUpdatedAt, String companyName, String
                postingName, String jobTitle, CompanySize companySize, Long detailClassificationId, String
                task, String requirement, String preferred, List<String> requiredSkills, LocalDateTime
                deadlineAt, String currentLabel, LocalDateTime currentAt, String memo, BigDecimal gpa,
                BigDecimal maxGpa, List<JobApplicationChecklistItemRequest> checklistItems,
                List<JobApplicationMetricRequest> metrics, List<JobApplicationEssayRequest> essays) {
        this(lastKnownUpdatedAt, companyName, postingName, jobTitle, companySize, detailClassificationId,
                task, requirement, preferred, requiredSkills, deadlineAt, currentLabel, currentAt, memo, gpa,
                maxGpa, checklistItems, metrics, essays, null, null, null);
    }

    @Schema(hidden = true)
    @AssertTrue(message = "expectedRevision 또는 lastKnownUpdatedAt 중 하나는 필수입니다.")
    public boolean isConflictTokenPresent() {
        return expectedRevision != null || lastKnownUpdatedAt != null;
    }

    @Schema(hidden = true)
    @AssertTrue(message = "학점과 만점은 모두 입력하거나 모두 비워야 하며, 학점은 만점 이하여야 합니다.")
    public boolean isGpaRangeValid() {
        if (gpa == null || maxGpa == null) {
            return gpa == null && maxGpa == null;
        }
        return gpa.compareTo(maxGpa) <= 0;
    }
}
