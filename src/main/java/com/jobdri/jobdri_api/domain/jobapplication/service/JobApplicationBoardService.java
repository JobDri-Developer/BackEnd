package com.jobdri.jobdri_api.domain.jobapplication.service;

import com.jobdri.jobdri_api.domain.audit.annotation.AuditLogEvent;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationPositionRequest;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationSort;
import com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationPeriod;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationBoardResponse;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationCardResponse;
import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationScheduleBadgeResponse;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplication;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationStage;
import com.jobdri.jobdri_api.domain.jobapplication.repository.JobApplicationEssayRepository;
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

import java.text.Collator;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import java.util.function.Predicate;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobApplicationBoardService {
    private final JobApplicationRepository applications;
    private final JobApplicationEssayRepository essays;
    private final UserService userService;
    private final UserRepository users;
    private final EntityManager entityManager;
    private final JobApplicationSchedulePolicy schedulePolicy;

    public JobApplicationBoardResponse getBoard(User principal, String query, JobApplicationSort sort) {
        return getBoard(principal, query, sort, false);
    }

    /** Applies search and favorites across all stages. */
    public JobApplicationBoardResponse getBoard(User principal, String query, JobApplicationSort sort, boolean favoritesOnly) {
        return getBoard(principal, query, sort, favoritesOnly, null);
    }

    /** Returns all columns with counts computed from the matching cards. A null stage includes every stage. */
    public JobApplicationBoardResponse getBoard(User principal, String query, JobApplicationSort sort,
                                                boolean favoritesOnly, JobApplicationStage selectedStage) {
        return getBoard(principal, query, sort, favoritesOnly, selectedStage, null, null, null);
    }

    /** Applies an optional period to the current-stage representative date before sorting and counting. */
    public JobApplicationBoardResponse getBoard(User principal, String query, JobApplicationSort sort,
                                                boolean favoritesOnly, JobApplicationStage selectedStage,
                                                JobApplicationPeriod period, LocalDate startDate, LocalDate endDate) {
        User user = userService.validateUser(principal);
        if (period == null && (startDate != null || endDate != null)) {
            throw new GeneralException(GeneralErrorCode.INVALID_PARAMETER, "날짜 범위에는 CUSTOM 기간을 지정해주세요.");
        }
        LocalDate today = schedulePolicy.today();
        Predicate<LocalDate> periodFilter = period == null ? date -> true : period.filter(today, startDate, endDate);
        JobApplicationSort effectiveSort = sort == null ? JobApplicationSort.CREATED_ASC : sort;
        List<JobApplication> cards = applications.findBoard(user.getId(), searchPattern(query), favoritesOnly, selectedStage);
        Map<Long, Long> counts = cards.isEmpty() ? Map.of() : essays.countActiveByUser(user.getId()).stream()
                .collect(Collectors.toMap(JobApplicationEssayRepository.Count::getJobApplicationId,
                        JobApplicationEssayRepository.Count::getQuestionCount));
        Map<Long, JobApplicationScheduleBadgeResponse> badges = cards.stream().collect(
                Collectors.toMap(JobApplication::getId, card -> schedulePolicy.badge(card, today)));
        Comparator<JobApplication> comparator = switch (effectiveSort) {
            case CREATED_ASC -> Comparator.comparing(JobApplication::getCreatedAt)
                    .thenComparing(JobApplication::getId);
            case CREATED_DESC -> Comparator.comparing(JobApplication::getCreatedAt).reversed()
                    .thenComparing(JobApplication::getId, Comparator.reverseOrder());
            case MANUAL -> Comparator.comparingInt(JobApplication::getStageOrder).thenComparing(JobApplication::getId);
            case NAME_ASC -> Comparator.comparing(JobApplicationBoardService::displayTitle,
                            Collator.getInstance(Locale.KOREAN))
                    .thenComparing(JobApplication::getId);
            case SCHEDULE_ASC -> Comparator.<JobApplication>comparingInt(
                            card -> scheduleGroup(badges.get(card.getId()).date(), today))
                    .thenComparingLong(card -> scheduleDateKey(badges.get(card.getId()).date(), today))
                    .thenComparing(JobApplication::getId);
        };
        List<JobApplicationBoardResponse.Column> columns = Arrays.stream(JobApplicationStage.values())
                .map(stage -> {
                    List<JobApplicationCardResponse> items = cards.stream()
                            .filter(card -> card.getStage() == stage)
                            .filter(card -> periodFilter.test(badges.get(card.getId()).date()))
                            .sorted(comparator)
                            .map(card -> JobApplicationCardResponse.from(card, counts.getOrDefault(card.getId(), 0L),
                                    badges.get(card.getId())))
                            .toList();
                    return new JobApplicationBoardResponse.Column(stage, items.size(), items);
                }).toList();
        return new JobApplicationBoardResponse(effectiveSort, columns);
    }

    @Transactional
    @AuditLogEvent(action = "JOB_APPLICATION_MOVE", targetType = "JOB_APPLICATION", targetId = "#arg1")
    public JobApplicationBoardResponse move(User principal, Long id, JobApplicationPositionRequest request) {
        if (request == null || request.targetStage() == null || request.targetIndex() == null
                || request.targetIndex() < 0) {
            throw new GeneralException(GeneralErrorCode.INVALID_PARAMETER, "단계와 0 이상의 targetIndex가 필요합니다.");
        }
        User user = userService.validateUser(principal);
        // Registration uses the same user lock. It protects empty columns and prevents
        // concurrent inserts while either column is being reordered.
        users.findByIdForUpdate(user.getId())
                .orElseThrow(() -> new GeneralException(GeneralErrorCode.USER_NOT_FOUND));
        JobApplication card = applications.findById(id)
                .orElseThrow(() -> new GeneralException(GeneralErrorCode.JOB_APPLICATION_NOT_FOUND));
        if (!card.getUser().getId().equals(user.getId())) {
            throw new GeneralException(GeneralErrorCode.FORBIDDEN, "해당 지원 카드에 접근할 수 없습니다.");
        }
        if (card.getArchivedAt() != null) {
            throw new GeneralException(GeneralErrorCode.JOB_APPLICATION_UPDATE_CONFLICT, "보관된 지원 카드는 이동할 수 없습니다.");
        }
        JobApplicationStage source = card.getStage();
        JobApplicationStage target = request.targetStage();
        List<JobApplication> locked = applications.lockActiveColumns(user.getId(),
                source == target ? List.of(source) : List.of(source, target));
        List<JobApplication> destination = new ArrayList<>(locked.stream()
                .filter(item -> item.getStage() == target && !item.getId().equals(id)).toList());
        if (request.targetIndex() > destination.size()) {
            throw new GeneralException(GeneralErrorCode.INVALID_PARAMETER, "targetIndex가 도착 열의 범위를 벗어났습니다.");
        }
        if (schedulePolicy.initializeAppliedOn(card, target)) {
            card.recordContentChange();
        }
        if (source != target) {
            reorder(locked.stream().filter(item -> item.getStage() == source && !item.getId().equals(id)).toList(), source);
        }
        destination.add(request.targetIndex(), card);
        reorder(destination, target);
        // Flush auditing timestamps and reload their database-normalized precision
        // before building the response.
        applications.flush();
        entityManager.clear();
        return getBoard(user, null, JobApplicationSort.MANUAL);
    }

    /**
     * 상세 저장에서 단계를 바꿀 때 카드를 도착 열의 마지막으로 옮긴다.
     * 호출자는 사용자 행 잠금을 잡은 트랜잭션 안에서 불러야 한다.
     */
    @Transactional
    public void moveToEnd(User user, JobApplication card, JobApplicationStage target) {
        JobApplicationStage source = card.getStage();
        if (source == target) {
            return;
        }
        if (card.getArchivedAt() != null) {
            throw new GeneralException(GeneralErrorCode.JOB_APPLICATION_UPDATE_CONFLICT, "보관된 지원 카드는 이동할 수 없습니다.");
        }
        List<JobApplication> locked = applications.lockActiveColumns(user.getId(), List.of(source, target));
        reorder(locked.stream().filter(item -> item.getStage() == source && !item.getId().equals(card.getId())).toList(), source);
        List<JobApplication> destination = new ArrayList<>(locked.stream()
                .filter(item -> item.getStage() == target && !item.getId().equals(card.getId()))
                .sorted(Comparator.comparingInt(JobApplication::getStageOrder).thenComparing(JobApplication::getId))
                .toList());
        schedulePolicy.initializeAppliedOn(card, target);
        destination.add(card);
        reorder(destination, target);
    }

    private static void reorder(List<JobApplication> cards, JobApplicationStage stage) {
        for (int i = 0; i < cards.size(); i++) {
            cards.get(i).moveTo(stage, i);
        }
    }

    private static String displayTitle(JobApplication card) {
        String name = card.getPostingName();
        return name == null || name.isBlank() ? card.getCompanyName().strip() : name.strip();
    }

    private static int scheduleGroup(LocalDate date, LocalDate today) {
        if (date == null) {
            return 2;
        }
        return date.isBefore(today) ? 1 : 0;
    }

    private static long scheduleDateKey(LocalDate date, LocalDate today) {
        if (date == null) {
            return 0;
        }
        return date.isBefore(today) ? -date.toEpochDay() : date.toEpochDay();
    }

    private static String searchPattern(String query) {
        String normalized = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        return "%" + normalized.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }
}
