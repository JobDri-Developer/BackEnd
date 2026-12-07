package com.jobdri.jobdri_api.domain.jobapplication.service;

import com.jobdri.jobdri_api.domain.audit.annotation.AuditLogEvent;
import com.jobdri.jobdri_api.domain.classification.entity.DetailClassification;
import com.jobdri.jobdri_api.domain.classification.repository.DetailClassificationRepository;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationChecklistItemRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationDetailUpdateRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationEssayRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationMetricRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationScheduleRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationDetailResponse;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplication;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationChecklistItem;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationEssay;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationMetric;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationInterview;
import com.jobdri.jobdri_api.domain.jobapplication.repository.JobApplicationRepository;
import com.jobdri.jobdri_api.domain.user.entity.User;
import com.jobdri.jobdri_api.domain.user.repository.UserRepository;
import com.jobdri.jobdri_api.domain.user.service.UserService;
import com.jobdri.jobdri_api.global.apiPayload.code.GeneralErrorCode;
import com.jobdri.jobdri_api.global.apiPayload.exception.GeneralException;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobApplicationDetailService {
    private final JobApplicationRepository jobApplicationRepository;
    private final DetailClassificationRepository detailClassificationRepository;
    private final UserService userService;
    private final UserRepository userRepository;
    private final JobApplicationBoardService boardService;
    private final EntityManager entityManager;
    private final JobApplicationSchedulePolicy schedulePolicy;

    public JobApplicationDetailResponse get(User user, Long jobApplicationId) {
        User validatedUser = userService.validateUser(user);
        return toResponse(getOwnedApplication(validatedUser, jobApplicationId));
    }

    @Transactional
    @AuditLogEvent(action = "JOB_APPLICATION_UPDATE", targetType = "JOB_APPLICATION", targetId = "#arg1")
    public JobApplicationDetailResponse update(
            User user,
            Long jobApplicationId,
            JobApplicationDetailUpdateRequest request
    ) {
        User validatedUser = lockValidatedUser(user);
        JobApplication application = getOwnedApplicationForUpdate(validatedUser, jobApplicationId);
        validateNotStale(application, request);
        DetailClassification detailClassification = findOptionalClassification(request.detailClassificationId());

        application.setPostingUrl(request.postingUrl());
        application.updateDetails(
                detailClassification,
                request.companyName().trim(),
                request.postingName().trim(),
                request.jobTitle().trim(),
                request.companySize(),
                request.task(),
                request.requirement(),
                request.preferred(),
                normalizeSkills(request.requiredSkills()),
                request.deadlineAt() == null ? application.getDeadlineAt() : request.deadlineAt(),
                request.currentLabel(),
                request.currentAt(),
                request.memo(),
                request.gpa(),
                request.maxGpa()
        );
        updateSchedule(application, request.schedule());
        application.replaceChecklistItems(toChecklistItems(application, request.checklistItems()));
        application.replaceMetrics(toMetrics(application, request.metrics()));
        application.replaceEssays(toEssays(application, request.essays()));
        if (request.stage() != null) {
            boardService.moveToEnd(validatedUser, application, request.stage());
        }

        jobApplicationRepository.flush();
        entityManager.clear();
        return toResponse(getOwnedApplication(validatedUser, jobApplicationId));
    }

    private JobApplicationDetailResponse toResponse(JobApplication application) {
        return JobApplicationDetailResponse.from(application, schedulePolicy.badge(application, schedulePolicy.today()));
    }

    private void updateSchedule(JobApplication application, JobApplicationScheduleRequest schedule) {
        if (schedule == null) {
            return;
        }
        if (schedule.hasField("deadlineAt")) {
            application.setDeadlineAt(schedule.getDeadlineAt());
        }
        if (schedule.hasField("appliedOn")) {
            application.setAppliedOn(schedule.getAppliedOn());
        }
        if (schedule.hasField("resultAnnouncementOn")) {
            application.setResultAnnouncementOn(schedule.getResultAnnouncementOn());
        }
        if (schedule.hasField("finalOutcome")) {
            application.setFinalOutcome(schedule.getFinalOutcome());
        }
        if (!schedule.hasField("interviews")) {
            return;
        }
        List<JobApplicationInterview> updated = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (var request : safeList(schedule.getInterviews())) {
            JobApplicationInterview interview;
            if (request.interviewId() == null) {
                interview = JobApplicationInterview.create(application);
            } else {
                if (!seen.add(request.interviewId())) {
                    throw new GeneralException(GeneralErrorCode.INVALID_PARAMETER, "면접 ID가 중복되었습니다.");
                }
                interview = application.getInterviews().stream()
                        .filter(item -> item.getId().equals(request.interviewId()))
                        .findFirst()
                        .orElseThrow(() -> new GeneralException(GeneralErrorCode.INVALID_PARAMETER,
                                "해당 공고에 속한 면접 ID가 아닙니다."));
            }
            interview.update(request.interviewOn(), request.interviewTime(), request.roundLabel());
            updated.add(interview);
        }
        application.replaceInterviews(updated);
    }

    private JobApplication getOwnedApplication(User user, Long jobApplicationId) {
        JobApplication application = jobApplicationRepository.findDetailedById(jobApplicationId)
                .orElseThrow(() -> notFound(jobApplicationId));
        validateOwner(application, user);
        return application;
    }

    private JobApplication getOwnedApplicationForUpdate(User user, Long jobApplicationId) {
        JobApplication application = jobApplicationRepository.findByIdForUpdate(jobApplicationId)
                .orElseThrow(() -> notFound(jobApplicationId));
        validateOwner(application, user);
        return application;
    }

    private void validateOwner(JobApplication application, User user) {
        if (!application.getUser().getId().equals(user.getId())) {
            throw new GeneralException(GeneralErrorCode.FORBIDDEN, "해당 지원 카드에 접근할 수 없습니다.");
        }
    }

    private void validateNotStale(JobApplication application, JobApplicationDetailUpdateRequest request) {
        boolean stale = request.expectedRevision() != null
                ? request.expectedRevision() != application.getContentRevision()
                // 구 클라이언트 호환. 같은 열의 다른 카드를 옮겨도 updatedAt이 바뀌므로 expectedRevision을 권장한다.
                : application.getUpdatedAt() != null && application.getUpdatedAt().isAfter(request.lastKnownUpdatedAt());
        if (stale) {
            throw new GeneralException(
                    GeneralErrorCode.JOB_APPLICATION_UPDATE_CONFLICT,
                    "지원 카드가 이미 수정되었습니다. 최신 정보를 다시 조회한 뒤 저장해주세요."
            );
        }
    }

    private DetailClassification findOptionalClassification(Long detailClassificationId) {
        if (detailClassificationId == null) {
            return null;
        }
        return detailClassificationRepository.findById(detailClassificationId)
                .orElseThrow(() -> new GeneralException(
                        GeneralErrorCode.CLASSIFICATION_NOT_FOUND,
                        "해당 소분류를 찾을 수 없습니다. detailClassificationId=" + detailClassificationId
                ));
    }

    private List<String> normalizeSkills(List<String> skills) {
        return safeList(skills).stream().map(String::trim).filter(skill -> !skill.isEmpty()).distinct().toList();
    }

    private List<JobApplicationChecklistItem> toChecklistItems(
            JobApplication application,
            List<JobApplicationChecklistItemRequest> requests
    ) {
        List<JobApplicationChecklistItemRequest> items = safeList(requests);
        return IntStream.range(0, items.size())
                .mapToObj(index -> JobApplicationChecklistItem.create(
                        application,
                        items.get(index).content().trim(),
                        items.get(index).completed(),
                        index
                ))
                .toList();
    }

    private List<JobApplicationMetric> toMetrics(
            JobApplication application,
            List<JobApplicationMetricRequest> requests
    ) {
        List<MetricRowNormalizer.Row> metrics = MetricRowNormalizer.normalize(requests,
                JobApplicationMetricRequest::type, JobApplicationMetricRequest::name, JobApplicationMetricRequest::value);
        return IntStream.range(0, metrics.size())
                .mapToObj(index -> JobApplicationMetric.create(
                        application,
                        metrics.get(index).type(),
                        metrics.get(index).name(),
                        metrics.get(index).value(),
                        index
                ))
                .toList();
    }

    private List<JobApplicationEssay> toEssays(
            JobApplication application,
            List<JobApplicationEssayRequest> requests
    ) {
        List<JobApplicationEssayRequest> essays = safeList(requests);
        return IntStream.range(0, essays.size())
                .mapToObj(index -> JobApplicationEssay.create(
                        application,
                        essays.get(index).question().trim(),
                        essays.get(index).answer(),
                        index
                ))
                .toList();
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private User lockValidatedUser(User user) {
        User validatedUser = userService.validateUser(user);
        return userRepository.findByIdForUpdate(validatedUser.getId())
                .orElseThrow(() -> new GeneralException(GeneralErrorCode.USER_NOT_FOUND));
    }

    private GeneralException notFound(Long jobApplicationId) {
        return new GeneralException(
                GeneralErrorCode.JOB_APPLICATION_NOT_FOUND,
                "해당 지원 카드를 찾을 수 없습니다. jobApplicationId=" + jobApplicationId
        );
    }
}
