package com.jobdri.jobdri_api.domain.jobapplication.repository;

import com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationHomeTaskResponse;
import com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationTask;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface JobApplicationTaskRepository extends JpaRepository<JobApplicationTask, Long> {
    String SUMMARY = """
            select new com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationHomeTaskResponse(
                task.id, application.id, application.postingName, application.companyName, task.title, task.dueDate,
                sum(case when item.completed = true then 1 else 0 end), count(item.content), task.completed, task.completedAt
            )
            from JobApplicationTask task
            join task.jobApplication application
            left join task.checklistItems item
            """;
    String GROUP_TASK = """
            group by task.id, application.id, application.postingName, application.companyName, task.title, task.dueDate,
                     task.completed, task.completedAt
            """;

    @Query(SUMMARY + """
            where application.user.id = :userId and task.completed = :completed
            """ + GROUP_TASK)
    List<JobApplicationHomeTaskResponse> findSummaries(@Param("userId") Long userId,
                                                       @Param("completed") boolean completed);

    interface HomeCandidate {
        Long getId();
        String getTitle();
        LocalDate getDueDate();
    }

    /** Keep the entire cutoff date for Korean title ordering, including an undated tie. */
    @Query("""
            select task.id as id, task.title as title, task.dueDate as dueDate
            from JobApplicationTask task join task.jobApplication app
            where app.user.id = :userId and app.archivedAt is null and task.completed = false
              and (:todayOnly = false or task.dueDate <= :today)
              and (:upcomingOnly = false or task.dueDate > :today or task.dueDate is null)
            order by task.dueDate asc nulls last
            fetch first :limit rows with ties
            """)
    List<HomeCandidate> findHomeCandidates(Long userId, LocalDate today, boolean todayOnly,
                                           boolean upcomingOnly, int limit);

    @Query(SUMMARY + """
            where application.user.id = :userId and application.archivedAt is null
              and task.completed = false and task.id in :ids
            """ + GROUP_TASK)
    List<JobApplicationHomeTaskResponse> findHomeSummaries(Long userId, List<Long> ids);

    @Query(SUMMARY + """
            where application.user.id = :userId and application.archivedAt is null and task.completed = true
            """ + GROUP_TASK + """
            order by task.completedAt asc nulls first, task.id desc
            fetch first :limit rows only
            """)
    List<JobApplicationHomeTaskResponse> findCompletedHome(Long userId, int limit);

    /** Fetches an application's tasks and their checklists together. */
    @EntityGraph(attributePaths = "checklistItems")
    List<JobApplicationTask> findAllByJobApplicationId(Long jobApplicationId);

    /** Looks up a task only within the given application. */
    Optional<JobApplicationTask> findByIdAndJobApplicationId(Long id, Long jobApplicationId);
}
