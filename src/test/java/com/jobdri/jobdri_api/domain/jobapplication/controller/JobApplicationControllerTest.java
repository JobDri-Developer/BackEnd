package com.jobdri.jobdri_api.domain.jobapplication.controller;

import com.jobdri.jobdri_api.domain.user.entity.User;
import com.jobdri.jobdri_api.domain.user.repository.UserRepository;
import com.jobdri.jobdri_api.global.security.UserDetailsImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import jakarta.persistence.EntityManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class JobApplicationControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired EntityManager entityManager;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository userRepository;
    @Autowired com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationService applications;
    @MockitoBean com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationIngestService ingestService;
    @MockitoBean com.jobdri.jobdri_api.domain.jobapplication.service.JobApplicationMockApplyService mockApplyService;

    @Test
    void registrationPersistsLinkEssaysAndDefaultsPostingName() throws Exception {
        User owner = saveUser();
        var result = mockMvc.perform(post("/api/job-applications")
                        .with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyName":"회사","jobTitle":"개발자",
                                 "postingUrl":"https://example.com/jobs/1",
                                 "requiredSkills":["Java"," Java ","SQL"],
                                 "essays":[{"question":"지원 동기","answer":"답변"},
                                           {"question":" ","answer":"제외"}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.postingName").value("개발자"))
                .andExpect(jsonPath("$.result.stage").value("PLANNED"))
                .andReturn();
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        long id = mapper.readTree(result.getResponse().getContentAsString()).path("result")
                .path("jobApplicationId").asLong();
        var detail = mockMvc.perform(get("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.postingUrl").value("https://example.com/jobs/1"))
                .andExpect(jsonPath("$.result.requiredSkills.length()").value(2))
                .andExpect(jsonPath("$.result.requiredSkills[0]").value("Java"))
                .andExpect(jsonPath("$.result.requiredSkills[1]").value("SQL"))
                .andExpect(jsonPath("$.result.essays.length()").value(1))
                .andExpect(jsonPath("$.result.essays[0].question").value("지원 동기"))
                .andExpect(jsonPath("$.result.essays[0].answer").value("답변"))
                .andReturn();
        mockMvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.columns[0].cards[0].postingUrl").value("https://example.com/jobs/1"))
                .andExpect(jsonPath("$.result.columns[0].cards[0].essayQuestionCount").value(1));
        String updatedAt = mapper.readTree(detail.getResponse().getContentAsString())
                .path("result").path("updatedAt").asText();
        mockMvc.perform(put("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyName":"회사","postingName":"개발자","jobTitle":"개발자",
                                 "lastKnownUpdatedAt":"%s","postingUrl":"https://example.com/jobs/2"}
                                """.formatted(updatedAt)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.postingUrl").value("https://example.com/jobs/2"));
    }

    @Test
    void registrationRejectsUnsafeUrlAndNonPlannedStage() throws Exception {
        User owner = saveUser();
        for (String extra : java.util.List.of(
                "\"postingUrl\":\"javascript:alert(1)\"", "\"initialStage\":\"INTERVIEW\"")) {
            mockMvc.perform(post("/api/job-applications").with(user(new UserDetailsImpl(owner)))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"companyName\":\"회사\",\"jobTitle\":\"개발자\"," + extra + "}"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    @DisplayName("모의지원 전환 API는 성공 결과와 422 missingFields 계약을 제공한다")
    void mockApplyConversionContract() throws Exception {
        User owner = saveUser();
        when(mockApplyService.createOrGet(any(), eq(100L))).thenReturn(
                new com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationMockApplyResponse(
                        100L, 200L, 300L,
                        com.jobdri.jobdri_api.domain.mockapply.entity.MockApplyStatus.APPLICATION_CREATED,
                        true
                )
        );
        when(mockApplyService.createOrGet(any(), eq(101L))).thenThrow(
                new com.jobdri.jobdri_api.global.apiPayload.exception.GeneralException(
                        com.jobdri.jobdri_api.global.apiPayload.code.GeneralErrorCode.JOB_APPLICATION_NOT_READY,
                        "모의지원 전환에 필요한 정보가 부족합니다.",
                        new com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationNotReadyResponse(
                                java.util.List.of("detailClassificationId", "task")
                        )
                )
        );

        mockMvc.perform(post("/api/job-applications/{id}/mock-apply", 100L)
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.jobApplicationId").value(100))
                .andExpect(jsonPath("$.result.jobPostingId").value(200))
                .andExpect(jsonPath("$.result.mockApplyId").value(300))
                .andExpect(jsonPath("$.result.status").value("APPLICATION_CREATED"))
                .andExpect(jsonPath("$.result.created").value(true));

        mockMvc.perform(post("/api/job-applications/{id}/mock-apply", 101L)
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("JOB_APPLICATION_NOT_READY"))
                .andExpect(jsonPath("$.error.missingFields[0]").value("detailClassificationId"))
                .andExpect(jsonPath("$.error.missingFields[1]").value("task"));
    }

    @Test
    @DisplayName("Clipper ingest API는 멱등 키와 입력 계약을 검증하고 결과를 반환한다")
    void ingestContract() throws Exception {
        User owner = saveUser();
        var card = com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationResponse.builder()
                .jobApplicationId(123L)
                .stage(com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationStage.PLANNED)
                .build();
        when(ingestService.ingest(any(), any())).thenReturn(
                new com.jobdri.jobdri_api.domain.jobapplication.dto.response.JobApplicationIngestResponse(
                        true, false, "지원 카드 등록에 성공했습니다.", null, java.util.List.of(), null, null, card
                )
        );

        mockMvc.perform(post("/api/job-applications/ingest")
                        .with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idempotencyKey": "clipper-123",
                                  "rawText": "잡드리 백엔드 개발자 채용 공고 원문입니다."
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.savedToDatabase").value(true))
                .andExpect(jsonPath("$.result.idempotentReplay").value(false))
                .andExpect(jsonPath("$.result.jobApplication.jobApplicationId").value(123));

        mockMvc.perform(post("/api/job-applications/ingest")
                        .with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idempotencyKey\":\"\",\"rawText\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.isSuccess").value(false));
    }

    @Test
    void boardRouteAndPositionContract() throws Exception {
        User owner = saveUser();
        var card = applications.create(owner,
                new com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationCreateRequest(
                        "기업", "공고", "직무", null, null, null, null, null, null, null, null, null, null));
        mockMvc.perform(get("/api/job-applications/board").with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.sort").value("CREATED_ASC"))
                .andExpect(jsonPath("$.result.columns.length()").value(4))
                .andExpect(jsonPath("$.result.columns[0].count").value(1));
        mockMvc.perform(patch("/api/job-applications/{id}/position", card.getJobApplicationId())
                        .with(user(new UserDetailsImpl(owner))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStage\":\"INTERVIEW\",\"targetIndex\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.columns[0].count").value(0))
                .andExpect(jsonPath("$.result.columns[2].cards[0].jobApplicationId").value(card.getJobApplicationId()));
        mockMvc.perform(patch("/api/job-applications/{id}/position", card.getJobApplicationId())
                        .with(user(new UserDetailsImpl(owner))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStage\":\"INTERVIEW\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/job-applications/board").param("sort", "INVALID")
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/job-applications/board"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("수동 등록 API는 최소 입력으로 독립 지원 카드를 반환한다")
    void createMinimalCard() throws Exception {
        User savedUser = saveUser();

        mockMvc.perform(post("/api/job-applications")
                        .with(user(new UserDetailsImpl(savedUser)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "companyName": "API 테스트 기업",
                                  "postingName": "백엔드 채용",
                                  "jobTitle": "백엔드 엔지니어"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.result.jobApplicationId").isNumber())
                .andExpect(jsonPath("$.result.stage").value("PLANNED"))
                .andExpect(jsonPath("$.result.stageOrder").value(0))
                .andExpect(jsonPath("$.result.sourceJobPostingId").doesNotExist())
                .andExpect(jsonPath("$.result.mockApplyId").doesNotExist());
    }

    @Test
    void rejectNullMetricElementBeforeCreatingCard() throws Exception {
        User savedUser = saveUser();
        mockMvc.perform(post("/api/job-applications")
                        .with(user(new UserDetailsImpl(savedUser)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyName":"회사","postingName":"공고","jobTitle":"직무",
                                 "metrics":[null]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQ_4002"));
    }

    @Test
    @DisplayName("수동 등록 API는 필수 스냅샷 필드 누락을 거절한다")
    void rejectMissingRequiredFields() throws Exception {
        User savedUser = saveUser();

        mockMvc.perform(post("/api/job-applications")
                        .with(user(new UserDetailsImpl(savedUser)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "companyName": " ",
                                  "postingName": "",
                                  "jobTitle": null
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value("REQ_4002"))
                .andExpect(jsonPath("$.error.length()").value(2));
    }

    @Test
    @DisplayName("상세 API는 세 탭 전체 저장 후 동일한 순서로 조회한다")
    void updateAndGetDetails() throws Exception {
        User owner = saveUser();
        var card = applications.create(owner,
                new com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationCreateRequest(
                        "기업", "공고", "직무", null, null, null, null, null, null, null, null, null, null));
        String body = """
                {
                  "lastKnownUpdatedAt": "%s",
                  "companyName": "수정 기업",
                  "postingName": "수정 공고",
                  "jobTitle": "수정 직무",
                  "requiredSkills": ["Java", "Spring"],
                  "memo": "면접 메모",
                  "gpa": 4.1,
                  "maxGpa": 4.5,
                  "checklistItems": [
                    {"content": "서류 제출", "completed": true},
                    {"content": "면접 준비", "completed": false}
                  ],
                  "metrics": [
                    {"type": "LANGUAGE", "name": "TOEIC", "value": "950"}
                  ],
                  "essays": [
                    {"question": "지원 동기", "answer": "답변"}
                  ]
                }
                """.formatted(card.getUpdatedAt());

        mockMvc.perform(put("/api/job-applications/{id}", card.getJobApplicationId())
                        .with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.companyName").value("수정 기업"))
                .andExpect(jsonPath("$.result.checklistItems[0].displayOrder").value(0))
                .andExpect(jsonPath("$.result.checklistItems[1].displayOrder").value(1))
                .andExpect(jsonPath("$.result.metrics[0].type").value("LANGUAGE"))
                .andExpect(jsonPath("$.result.essays[0].question").value("지원 동기"));

        mockMvc.perform(get("/api/job-applications/{id}", card.getJobApplicationId())
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.requiredSkills[0]").value("Java"))
                .andExpect(jsonPath("$.result.memo").value("면접 메모"))
                .andExpect(jsonPath("$.result.checklistItems[0].content").value("서류 제출"));
    }

    @ParameterizedTest
    @CsvSource({
            "2026-12-01T18:00:00, , ",
            ", 2026-11-25T14:30:00, 면접 예정",
            ", , "
    })
    @DisplayName("기존 일정 세 조합은 상세 조회 및 메모 수정 후 재조회에서도 유지된다")
    void preservesLegacyScheduleAfterUpdatingMemo(
            String deadlineAt, String currentAt, String currentLabel
    ) throws Exception {
        User owner = saveUser();
        var request = objectMapper.createObjectNode()
                .put("companyName", "기업")
                .put("postingName", "공고")
                .put("jobTitle", "직무")
                .put("deadlineAt", deadlineAt)
                .put("currentAt", currentAt)
                .put("currentLabel", currentLabel);
        var created = mockMvc.perform(post("/api/job-applications")
                        .with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("result").path("jobApplicationId").asLong();
        entityManager.flush();
        entityManager.clear();

        var firstGet = mockMvc.perform(get("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andReturn();
        var before = objectMapper.readTree(firstGet.getResponse().getContentAsString()).path("result");
        for (String field : java.util.List.of("deadlineAt", "currentAt", "currentLabel")) {
            assertThat(before.get(field)).as("최초 조회 %s", field).isEqualTo(request.get(field));
        }

        request.put("expectedRevision", before.path("revision").asLong())
                .put("memo", "일정 외 메모 수정");
        mockMvc.perform(put("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        var secondGet = mockMvc.perform(get("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.memo").value("일정 외 메모 수정"))
                .andReturn();
        var after = objectMapper.readTree(secondGet.getResponse().getContentAsString()).path("result");
        for (String field : java.util.List.of("deadlineAt", "currentAt", "currentLabel")) {
            assertThat(after.get(field)).as("수정 후 재조회 %s", field).isEqualTo(before.get(field));
        }
        assertThat(after.path("revision").asLong()).isEqualTo(before.path("revision").asLong() + 1);

        var changedRequest = request.deepCopy()
                .put("expectedRevision", after.path("revision").asLong())
                .put("deadlineAt", "2026-12-10T18:00:00")
                .put("currentAt", "2026-12-05T14:30:00")
                .put("currentLabel", "변경된 면접")
                .put("memo", "다른 편집에서 저장한 메모");
        mockMvc.perform(put("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(changedRequest)))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        var changedGet = mockMvc.perform(get("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andReturn();
        var changed = objectMapper.readTree(changedGet.getResponse().getContentAsString()).path("result");
        for (String field : java.util.List.of("deadlineAt", "currentAt", "currentLabel", "memo")) {
            assertThat(changed.get(field)).as("선행 변경 %s", field).isEqualTo(changedRequest.get(field));
        }
        assertThat(changed.path("revision").asLong()).isEqualTo(after.path("revision").asLong() + 1);

        request.put("expectedRevision", after.path("revision").asLong())
                .put("memo", "오래된 편집에서 시도한 메모");
        mockMvc.perform(put("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict());
        entityManager.flush();
        entityManager.clear();

        var conflictGet = mockMvc.perform(get("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andReturn();
        var unchanged = objectMapper.readTree(conflictGet.getResponse().getContentAsString()).path("result");
        for (String field : java.util.List.of("deadlineAt", "currentAt", "currentLabel", "memo", "revision")) {
            assertThat(unchanged.get(field)).as("충돌 후 재조회 %s", field).isEqualTo(changed.get(field));
        }

        var retry = changedRequest.deepCopy()
                .put("expectedRevision", unchanged.path("revision").asLong())
                .put("memo", "최신 조회 후 재시도한 메모");
        mockMvc.perform(put("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(retry)))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        var retryGet = mockMvc.perform(get("/api/job-applications/{id}", id)
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.memo").value("최신 조회 후 재시도한 메모"))
                .andReturn();
        var retried = objectMapper.readTree(retryGet.getResponse().getContentAsString()).path("result");
        for (String field : java.util.List.of("deadlineAt", "currentAt", "currentLabel")) {
            assertThat(retried.get(field)).as("재시도 후 일정 %s", field).isEqualTo(changed.get(field));
        }
        assertThat(retried.path("revision").asLong()).isEqualTo(changed.path("revision").asLong() + 1);
    }

    @Test
    @DisplayName("보관·보관함·복원·영구삭제 API 계약을 제공한다")
    void archiveRestoreAndDeleteRoutes() throws Exception {
        User owner = saveUser();
        var card = applications.create(owner,
                new com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationCreateRequest(
                        "보관 기업", "보관 공고", "보관 직무", null, null,
                        null, null, null, null, null, null, null, null));

        mockMvc.perform(post("/api/job-applications/{id}/archive", card.getJobApplicationId())
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.archivedAt").isNotEmpty());
        mockMvc.perform(get("/api/job-applications/archive")
                        .param("page", "0")
                        .param("size", "10")
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.totalElements").value(1))
                .andExpect(jsonPath("$.result.content[0].jobApplicationId").value(card.getJobApplicationId()));
        mockMvc.perform(post("/api/job-applications/{id}/restore", card.getJobApplicationId())
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.archivedAt").doesNotExist());
        mockMvc.perform(delete("/api/job-applications/{id}", card.getJobApplicationId())
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/job-applications/{id}", card.getJobApplicationId())
                        .with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_APPLICATION_4041"));
    }

    @Test
    @DisplayName("단계별 일정은 재조회·부분 수정·단계 왕복 후 유지되고 면접 ID별 수정과 삭제를 지원한다")
    void savesStructuredSchedulesAndPreservesOmittedFields() throws Exception {
        User owner = saveUser();
        var card = applications.create(owner,
                new com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationCreateRequest(
                        "기업", "공고", "직무", null, null, null, null, null, null,
                        java.time.LocalDateTime.of(2026, 12, 20, 18, 0), null, "기존 라벨",
                        java.time.LocalDateTime.of(2026, 12, 10, 12, 0)));
        long id = card.getJobApplicationId();
        var initial = readScheduleDetail(owner, id);
        assertThat(initial.path("schedule").path("finalOutcome").asText()).isEqualTo("PENDING");
        var saved = saveSchedule(owner, id, initial.path("revision").asLong(), """
                {"appliedOn":"2026-12-07","resultAnnouncementOn":"2026-12-30",
                 "interviews":[
                   {"interviewOn":"2026-12-10","interviewTime":"14:30:00","roundLabel":"1차"},
                   {"interviewOn":"2026-12-15","roundLabel":"최종"}]}
                """);
        var schedule = saved.path("schedule");
        assertThat(schedule.path("deadlineAt").asText()).isEqualTo("2026-12-20T18:00:00");
        assertThat(schedule.path("appliedOn").asText()).isEqualTo("2026-12-07");
        assertThat(schedule.path("resultAnnouncementOn").asText()).isEqualTo("2026-12-30");
        assertThat(schedule.path("interviews").size()).isEqualTo(2);
        assertThat(schedule.path("interviews").get(0).path("interviewTime").asText()).isEqualTo("14:30:00");
        assertThat(schedule.path("interviews").get(1).path("interviewTime").isNull()).isTrue();
        long firstId = schedule.path("interviews").get(0).path("interviewId").asLong();
        long secondId = schedule.path("interviews").get(1).path("interviewId").asLong();

        var passed = saveSchedule(owner, id, saved.path("revision").asLong(), """
                {"finalOutcome":"PASSED"}
                """);
        assertThat(passed.path("schedule").path("resultAnnouncementOn")).isEqualTo(schedule.path("resultAnnouncementOn"));
        assertThat(passed.path("schedule").path("interviews")).isEqualTo(schedule.path("interviews"));

        var updated = saveSchedule(owner, id, passed.path("revision").asLong(), """
                {"interviews":[
                  {"interviewId":%d,"interviewOn":"2026-12-11","roundLabel":"직무"},
                  {"interviewId":%d,"interviewOn":"2026-12-15","roundLabel":"최종"}]}
                """.formatted(firstId, secondId));
        assertThat(updated.path("schedule").path("interviews").get(0).path("interviewId").asLong()).isEqualTo(firstId);
        assertThat(updated.path("schedule").path("interviews").get(0).path("interviewOn").asText()).isEqualTo("2026-12-11");
        var deleted = saveSchedule(owner, id, updated.path("revision").asLong(), """
                {"interviews":[{"interviewId":%d,"interviewOn":"2026-12-15","roundLabel":"최종"}]}
                """.formatted(secondId));
        assertThat(deleted.path("schedule").path("interviews").size()).isEqualTo(1);
        assertThat(deleted.path("schedule").path("interviews").get(0).path("interviewId").asLong()).isEqualTo(secondId);

        var moveBody = objectMapper.createObjectNode().put("companyName", "기업").put("postingName", "공고")
                .put("jobTitle", "직무").put("memo", "단계 왕복");
        var latest = deleted;
        for (String stage : java.util.List.of("INTERVIEW", "COMPLETED", "PLANNED")) {
            moveBody.put("expectedRevision", latest.path("revision").asLong()).put("stage", stage);
            mockMvc.perform(put("/api/job-applications/{id}", id).with(user(new UserDetailsImpl(owner)))
                            .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(moveBody)))
                    .andExpect(status().isOk());
            latest = readScheduleDetail(owner, id);
            assertThat(latest.path("stage").asText()).isEqualTo(stage);
            assertThat(latest.path("schedule")).isEqualTo(deleted.path("schedule"));
        }

        var cleared = saveSchedule(owner, id, latest.path("revision").asLong(), """
                {"deadlineAt":null,"appliedOn":null,"resultAnnouncementOn":null,
                 "finalOutcome":null,"interviews":[]}
                """);
        assertThat(cleared.path("schedule").path("deadlineAt").isNull()).isTrue();
        assertThat(cleared.path("schedule").path("appliedOn").isNull()).isTrue();
        assertThat(cleared.path("schedule").path("resultAnnouncementOn").isNull()).isTrue();
        assertThat(cleared.path("schedule").path("finalOutcome").asText()).isEqualTo("PENDING");
        assertThat(cleared.path("schedule").path("interviews").isEmpty()).isTrue();
        var beforeDelete = saveSchedule(owner, id, cleared.path("revision").asLong(),
                "{\"interviews\":[{\"interviewOn\":\"2026-12-20\"}]}");
        long cascadeId = beforeDelete.path("schedule").path("interviews").get(0).path("interviewId").asLong();
        mockMvc.perform(delete("/api/job-applications/{id}", id).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
        assertThat(entityManager.find(
                com.jobdri.jobdri_api.domain.jobapplication.entity.JobApplicationInterview.class, cascadeId)).isNull();
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("잘못된 면접 입력·다른 공고 면접 ID·오래된 revision과 타인 일정 수정을 거절한다")
    void rejectsInvalidScheduleAndCrossApplicationInterview() throws Exception {
        User owner = saveUser();
        User other = saveUser();
        var card = applications.create(owner,
                new com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationCreateRequest(
                        "기업", "공고", "직무", null, null, null, null, null, null, null, null, null, null));
        var otherCard = applications.create(other,
                new com.jobdri.jobdri_api.domain.jobapplication.dto.request.JobApplicationCreateRequest(
                        "기업", "타인 공고", "직무", null, null, null, null, null, null, null, null, null, null));
        var otherSaved = saveSchedule(other, otherCard.getJobApplicationId(), 0, """
                {"interviews":[{"interviewOn":"2026-12-10"}]}
                """);
        long foreignId = otherSaved.path("schedule").path("interviews").get(0).path("interviewId").asLong();
        var current = saveSchedule(owner, card.getJobApplicationId(), 0, """
                {"appliedOn":"2026-12-07","interviews":[{"interviewOn":"2026-12-11"}]}
                """);
        long ownId = current.path("schedule").path("interviews").get(0).path("interviewId").asLong();
        for (String schedule : java.util.List.of(
                "{\"interviews\":[{}]}",
                "{\"interviews\":[null]}",
                "{\"finalOutcome\":\"UNKNOWN\"}",
                "{\"appliedOn\":\"2026-02-30\"}",
                "{\"interviews\":[{\"interviewOn\":\"2026-12-12\",\"interviewTime\":\"25:00:00\"}]}",
                "{\"interviews\":[{\"interviewId\":%d,\"interviewOn\":\"2026-12-10\"}]}".formatted(foreignId),
                "{\"interviews\":[{\"interviewId\":%d,\"interviewOn\":\"2026-12-10\"},{\"interviewId\":%d,\"interviewOn\":\"2026-12-12\"}]}".formatted(ownId, ownId))) {
            var body = objectMapper.createObjectNode().put("companyName", "기업").put("postingName", "공고")
                    .put("jobTitle", "직무").put("expectedRevision", current.path("revision").asLong());
            body.set("schedule", objectMapper.readTree(schedule));
            mockMvc.perform(put("/api/job-applications/{id}", card.getJobApplicationId())
                            .with(user(new UserDetailsImpl(owner))).contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(body)))
                    .andExpect(status().isBadRequest());
            assertThat(readScheduleDetail(owner, card.getJobApplicationId())).isEqualTo(current);
        }
        var stale = objectMapper.createObjectNode().put("companyName", "기업").put("postingName", "공고")
                .put("jobTitle", "직무").put("expectedRevision", 0).put("memo", "충돌");
        stale.set("schedule", objectMapper.readTree("{\"appliedOn\":null}"));
        mockMvc.perform(put("/api/job-applications/{id}", card.getJobApplicationId())
                        .with(user(new UserDetailsImpl(owner))).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(stale)))
                .andExpect(status().isConflict());
        assertThat(readScheduleDetail(owner, card.getJobApplicationId())).isEqualTo(current);
        stale.put("expectedRevision", current.path("revision").asLong());
        mockMvc.perform(put("/api/job-applications/{id}", card.getJobApplicationId())
                        .with(user(new UserDetailsImpl(other))).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(stale)))
                .andExpect(status().isForbidden());
    }

    private com.fasterxml.jackson.databind.JsonNode saveSchedule(User owner, long id, long revision, String schedule)
            throws Exception {
        var body = objectMapper.createObjectNode().put("companyName", "기업").put("postingName", "공고")
                .put("jobTitle", "직무").put("expectedRevision", revision).put("memo", "일정 메모");
        body.set("schedule", objectMapper.readTree(schedule));
        mockMvc.perform(put("/api/job-applications/{id}", id).with(user(new UserDetailsImpl(owner)))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk());
        return readScheduleDetail(owner, id);
    }

    private com.fasterxml.jackson.databind.JsonNode readScheduleDetail(User owner, long id) throws Exception {
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            entityManager.flush();
            entityManager.clear();
        });
        var response = mockMvc.perform(get("/api/job-applications/{id}", id).with(user(new UserDetailsImpl(owner))))
                .andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(response.getResponse().getContentAsString()).path("result");
    }

    private User saveUser() {
        return userRepository.save(User.signup(
                "API 테스트 사용자",
                "application-controller-" + UUID.randomUUID() + "@example.com",
                "encoded-password"
        ));
    }
}
