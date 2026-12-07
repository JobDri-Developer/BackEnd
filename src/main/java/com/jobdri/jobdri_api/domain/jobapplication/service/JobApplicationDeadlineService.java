package com.jobdri.jobdri_api.domain.jobapplication.service;

import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationDeadlineResponse;
import com.jobdri.jobdri_api.domain.jobapplication.repository.JobApplicationRepository;
import com.jobdri.jobdri_api.domain.jobapplication.repository.JobApplicationRepository.DeadlineRow;
import com.jobdri.jobdri_api.domain.user.entity.User;
import com.jobdri.jobdri_api.domain.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobApplicationDeadlineService {
    private static final int HOME_LIMIT = 4;
    private final JobApplicationRepository applications;
    private final UserService userService;
    private final JobApplicationSchedulePolicy schedulePolicy;

    public List<JobApplicationDeadlineResponse> getUpcoming(User principal) {
        User user = userService.validateUser(principal);
        LocalDate today = schedulePolicy.today();
        Comparator<DeadlineRow> order = Comparator.comparing(
                        (DeadlineRow row) -> row.getDeadlineAt() == null ? null : row.getDeadlineAt().toLocalDate(),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(JobApplicationDeadlineService::title, Collator.getInstance(Locale.KOREAN))
                .thenComparing(DeadlineRow::getJobApplicationId);
        return applications.findUpcomingDeadlineCandidates(user.getId(), today.atStartOfDay()).stream()
                .sorted(order)
                .limit(HOME_LIMIT)
                .map(row -> new JobApplicationDeadlineResponse(row.getJobApplicationId(), row.getCompanyName(),
                        title(row), row.getJobTitle(), row.getStage(), row.getDeadlineAt(),
                        schedulePolicy.deadlineBadge(row.getDeadlineAt(), today)))
                .toList();
    }

    private static String title(DeadlineRow row) {
        String postingName = row.getPostingName();
        return postingName == null || postingName.isBlank() ? row.getCompanyName().strip() : postingName.strip();
    }
}
