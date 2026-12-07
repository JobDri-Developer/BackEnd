package com.jobdri.jobdri_api.domain.jobapplication.controller;

import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationCreateRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationDetailUpdateRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationFromJobPostingRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationIngestRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationPositionRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationSort;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationPeriod;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationArchiveItemResponse;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationBoardResponse;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationDetailResponse;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationIngestResponse;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationMockApplyResponse;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationResponse;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationStage;
import com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationArchiveService;
import com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationBoardService;
import com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationDeadlineService;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationDeadlineResponse;
import com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationDetailService;
import com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationIngestService;
import com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationMockApplyService;
import com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationService;
import com.jobdri.jobdri_api.domain.user.service.UserService;
import com.jobdri.jobdri_api.global.apiPayload.ApiResponse;
import com.jobdri.jobdri_api.global.security.UserDetailsImpl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/job-applications")
@Tag(name = "JobApplication", description = "실제 지원관리 카드 API")
public class JobApplicationController {
    private final JobApplicationService jobApplicationService;
    private final UserService userService;
    private final JobApplicationBoardService jobApplicationBoardService;
    private final JobApplicationDeadlineService jobApplicationDeadlineService;
    private final JobApplicationDetailService jobApplicationDetailService;
    private final JobApplicationArchiveService jobApplicationArchiveService;
    private final JobApplicationIngestService jobApplicationIngestService;
    private final JobApplicationMockApplyService jobApplicationMockApplyService;

    @Operation(summary = "홈 마감 공고 조회", description = "본인의 활성 공고에서 오늘 이후 서류 마감일 순으로 최대 4개를 반환합니다. 같은 날짜는 이름순이며 마감일 없는 공고는 뒤에 배치합니다.")
    @GetMapping("/upcoming-deadlines")
    public ApiResponse<List<JobApplicationDeadlineResponse>> upcomingDeadlines(
            @AuthenticationPrincipal UserDetailsImpl userDetails
    ) {
        return ApiResponse.onSuccess("홈 마감 공고 조회에 성공했습니다.",
                jobApplicationDeadlineService.getUpcoming(validateAuthenticatedUser(userDetails)));
    }

    /** Returns all four board columns, with cards restricted to the requested stage when supplied. */
    @Operation(summary = "지원관리 칸반 조회", description = "활성 카드를 4개 열로 반환합니다. 검색, 즐겨찾기, 지원 단계와 기간 필터를 함께 적용할 수 있으며 count는 필터 적용 후 카드 수입니다. 기본 정렬은 CREATED_ASC(오래된 등록순)이며 CREATED_DESC·NAME_ASC·SCHEDULE_ASC를 지원합니다. 각 컬럼 안에서 정렬합니다.")
    @GetMapping("/board")
    public ApiResponse<JobApplicationBoardResponse> board(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "CREATED_ASC") JobApplicationSort sort,
            @RequestParam(defaultValue = "false") boolean favoritesOnly,
            @RequestParam(required = false) JobApplicationStage stage,
            @RequestParam(required = false) JobApplicationPeriod period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate
    ) {
        return ApiResponse.onSuccess("지원관리 칸반 조회에 성공했습니다.",
                jobApplicationBoardService.getBoard(validateAuthenticatedUser(userDetails), query, sort,
                        favoritesOnly, stage, period, startDate, endDate));
    }

    @Operation(summary = "지원 카드 이동", description = "카드를 제거한 도착 열의 0 기반 targetIndex에 삽입합니다. 필터링된 화면의 인덱스가 아닌 전체 열 기준이며, 저장 후 전체 MANUAL 보드를 반환합니다.")
    @PatchMapping("/{jobApplicationId}/position")
    public ApiResponse<JobApplicationBoardResponse> move(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @PathVariable Long jobApplicationId,
            @Valid @RequestBody JobApplicationPositionRequest request
    ) {
        return ApiResponse.onSuccess("지원 카드 이동에 성공했습니다.",
                jobApplicationBoardService.move(validateAuthenticatedUser(userDetails), jobApplicationId, request));
    }

    @Operation(summary = "지원 카드 보관", description = "활성 보드에서 카드를 제외하고 보관 시각을 기록합니다. 남은 열의 수동 순서는 연속으로 정리합니다.")
    @PostMapping("/{jobApplicationId}/archive")
    public ApiResponse<JobApplicationResponse> archive(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @PathVariable Long jobApplicationId
    ) {
        return ApiResponse.onSuccess(
                "지원 카드 보관에 성공했습니다.",
                jobApplicationArchiveService.archive(validateAuthenticatedUser(userDetails), jobApplicationId)
        );
    }

    @Operation(summary = "지원 카드 복원", description = "보관 전 단계를 유지하며 해당 단계의 마지막 순서로 복원합니다.")
    @PostMapping("/{jobApplicationId}/restore")
    public ApiResponse<JobApplicationResponse> restore(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @PathVariable Long jobApplicationId
    ) {
        return ApiResponse.onSuccess(
                "지원 카드 복원에 성공했습니다.",
                jobApplicationArchiveService.restore(validateAuthenticatedUser(userDetails), jobApplicationId)
        );
    }

    @Operation(summary = "지원 카드 보관함 조회", description = "보관 시각과 ID 내림차순으로 현재 사용자의 보관 카드를 페이지 조회합니다.")
    @GetMapping("/archive")
    public ApiResponse<Page<JobApplicationArchiveItemResponse>> archivePage(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        return ApiResponse.onSuccess(
                "지원 카드 보관함 조회에 성공했습니다.",
                jobApplicationArchiveService.getArchive(validateAuthenticatedUser(userDetails), page, size)
        );
    }

    @Operation(summary = "지원 카드 영구 삭제", description = "지원 카드와 카드가 직접 소유한 상세 데이터만 삭제합니다. 출처 공고와 연결된 모의지원은 유지합니다.")
    @DeleteMapping("/{jobApplicationId}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @PathVariable Long jobApplicationId
    ) {
        jobApplicationArchiveService.delete(validateAuthenticatedUser(userDetails), jobApplicationId);
        return ApiResponse.onSuccess("지원 카드 영구 삭제에 성공했습니다.", null);
    }

    @Operation(summary = "지원 카드 수동 등록", description = "분석을 시작하지 않고 독립적인 지원관리 카드를 생성합니다.")
    @PostMapping
    public ApiResponse<JobApplicationResponse> create(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @Valid @RequestBody JobApplicationCreateRequest request
    ) {
        var user = validateAuthenticatedUser(userDetails);
        return ApiResponse.onSuccess("지원 카드 등록에 성공했습니다.", jobApplicationService.create(user, request));
    }

    @Operation(summary = "Clipper 공고를 지원 카드로 등록", description = "텍스트·이미지 공고를 추출하고 분류해 PLANNED 마지막에 독립 카드를 생성합니다. idempotencyKey를 반복하면 기존 카드를 반환하며 JobPosting·MockApply·분석 결과는 생성하지 않습니다.")
    @PostMapping("/ingest")
    public ApiResponse<JobApplicationIngestResponse> ingest(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @Valid @RequestBody JobApplicationIngestRequest request
    ) {
        return ApiResponse.onSuccess(
                "Clipper 공고 처리에 성공했습니다.",
                jobApplicationIngestService.ingest(validateAuthenticatedUser(userDetails), request)
        );
    }

    @Operation(summary = "지원 카드에서 모의지원 시작", description = "카드 스냅샷으로 별도 JobPosting과 실제 공고형 MockApply를 원자적으로 생성합니다. 소분류가 없으면 자동 분류하고, 비어 있는 주요 업무·자격 요건·우대 사항은 직무명 기반 기본 문장으로 채웁니다. 반복 호출은 연결된 모의지원을 반환합니다.")
    @io.swagger.v3.oas.annotations.responses.ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "모의지원 생성 또는 기존 연결 반환"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "422",
                    description = "소분류를 자동으로 정하지 못함. error.missingFields와 선택용 error.classificationCandidates 반환"
            )
    })
    @PostMapping("/{jobApplicationId}/mock-apply")
    public ApiResponse<JobApplicationMockApplyResponse> createMockApply(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @PathVariable Long jobApplicationId
    ) {
        return ApiResponse.onSuccess(
                "지원 카드의 모의지원 전환에 성공했습니다.",
                jobApplicationMockApplyService.createOrGet(
                        validateAuthenticatedUser(userDetails), jobApplicationId
                )
        );
    }

    @Operation(summary = "저장 공고에서 지원 카드 등록", description = "내 저장 공고의 현재 값을 복사해 이후 독립적으로 관리되는 지원 카드를 생성합니다.")
    @PostMapping("/from-job-posting")
    public ApiResponse<JobApplicationResponse> createFromJobPosting(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @Valid @RequestBody JobApplicationFromJobPostingRequest request
    ) {
        var user = validateAuthenticatedUser(userDetails);
        return ApiResponse.onSuccess(
                "저장 공고에서 지원 카드 등록에 성공했습니다.",
                jobApplicationService.createFromJobPosting(user, request)
        );
    }

    @Operation(summary = "지원 카드 상세 조회", description = "공고 스냅샷과 체크리스트·정량 스펙·실제 제출용 자기소개서를 전달된 순서대로 조회합니다.")
    @GetMapping("/{jobApplicationId}")
    public ApiResponse<JobApplicationDetailResponse> get(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @PathVariable Long jobApplicationId
    ) {
        var user = validateAuthenticatedUser(userDetails);
        return ApiResponse.onSuccess("지원 카드 상세 조회에 성공했습니다.", jobApplicationDetailService.get(user, jobApplicationId));
    }

    @Operation(summary = "지원 카드 상세 전체 저장", description = "공고 스냅샷과 세 탭 데이터를 한 트랜잭션에서 전체 교체합니다. stage를 넣으면 같은 트랜잭션에서 도착 열의 마지막으로 옮깁니다. expectedRevision이 서버 revision과 다르면 409를 반환합니다.")
    @PutMapping("/{jobApplicationId}")
    public ApiResponse<JobApplicationDetailResponse> update(
            @AuthenticationPrincipal UserDetailsImpl userDetails,
            @PathVariable Long jobApplicationId,
            @Valid @RequestBody JobApplicationDetailUpdateRequest request
    ) {
        var user = validateAuthenticatedUser(userDetails);
        return ApiResponse.onSuccess(
                "지원 카드 상세 저장에 성공했습니다.",
                jobApplicationDetailService.update(user, jobApplicationId, request)
        );
    }

    private com.jobdri.jobdri_api.domain.user.entity.User validateAuthenticatedUser(UserDetailsImpl userDetails) {
        return userService.validateUser(userDetails == null ? null : userDetails.getUser());
    }
}
