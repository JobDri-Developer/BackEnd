# 지원관리 상세 API

기본 경로는 `/api/job-applications`이며 모든 요청은 로그인 사용자의 카드만 조회하거나 수정할 수 있다. 카드의 공고 정보와 상세 항목은 원본 `JobPosting` 및 `MockApply`와 자동 동기화되지 않는 독립 스냅샷이다.

## 상세 조회

`GET /api/job-applications/{jobApplicationId}`는 공고 스냅샷, 현재 일정/라벨, 메모, 학점과 체크리스트·정량 스펙·실제 제출용 자기소개서를 반환한다. 각 목록은 저장된 `displayOrder` 오름차순이다.

## 상세 전체 저장

`PUT /api/job-applications/{jobApplicationId}`는 아래 데이터를 한 트랜잭션에서 저장한다.

- 공고 스냅샷: 회사명, 공고명, 직무명, 회사 규모, 직무 분류, JD 상세, 기술 태그, 마감 일시
- 진행 정보: 자유 형식 라벨과 예정 일시, 지원 및 면접 메모
- 정량 정보: `gpa`, `maxGpa`, `metrics`
- 세부 목록: `checklistItems`, `metrics`, `essays`

목록 필드가 누락되거나 `null`이면 빈 목록으로 간주하며, 전달된 목록은 기존 목록을 완전히 교체한다.

### 동시 수정 충돌

상세 조회와 저장 응답의 `revision`을 다음 요청의 `expectedRevision`으로 전달한다. 서버의 revision과 다르면 `409 JOB_APPLICATION_4091`을 반환한다. revision은 상세 저장 때만 오르며, 드래그·보관·복원처럼 순서만 바뀌는 변경은 revision을 올리지 않는다.

`lastKnownUpdatedAt`은 구 클라이언트 호환용으로만 남아 있다. `expectedRevision`이 없을 때만 `updatedAt`과 비교하며, 같은 열의 다른 카드를 옮겨도 `updatedAt`이 바뀌어 불필요한 409가 날 수 있다. 둘 다 없으면 400이다.

### 단계 변경

`stage`를 넣으면 같은 트랜잭션에서 단계를 바꾼다. 현재 단계와 다르면 카드를 도착 열의 마지막으로 옮기고 출발 열의 순서를 당긴다. 생략하거나 현재 단계와 같으면 단계와 순서를 유지한다. 보관된 카드의 단계를 바꾸면 409다. 따라서 상세 모달에서는 `PATCH /position`을 따로 부르지 않는다.

### 정량 스펙

정량 스펙의 `type`은 `CERTIFICATE`, `LANGUAGE`, `AWARD`, `CUSTOM` 중 하나다. 등록·상세 저장·마스터 이력서 저장이 같은 규칙으로 빈 행을 정리한다.

- `name`이 비어 있으면 행을 제외한다.
- `name`이 있는데 `type`이 없으면 400이다.
- `value`가 비어 있으면 `CERTIFICATE`는 `보유`, `AWARD`는 `취득일 미입력`으로 저장하고, `LANGUAGE`와 `CUSTOM`은 행을 제외한다.
- 제외 후 남은 행에 0부터 `displayOrder`를 다시 매긴다.

학점과 만점은 둘 다 입력하거나 둘 다 비워야 하며 `0 <= gpa <= maxGpa`여야 한다.

기본 제한은 기술 태그 20개(각 50자), 체크리스트 100개(각 200자), 자기소개서 20개(질문 1,000자·답변 10,000자), 메모 10,000자, 진행 라벨 100자다. 모든 일시는 ISO `LocalDateTime` 형식이며 Asia/Seoul 기준으로 해석한다.

## 상세 저장 시 단계 변경

요청의 선택 필드 `stage`에 `PLANNED`, `DOCUMENT`, `INTERVIEW`, `COMPLETED` 중 하나를 전달한다.
생략하거나 `null`이면 기존 단계와 순서를 유지하며, 현재 단계와 같은 값을 전달해도 순서를 변경하지 않는다.
다른 단계를 지정하면 도착 단계 마지막에 배치하고 출발 단계의 순서를 연속으로 정리한다.
보관된 카드는 다른 단계로 변경할 수 없으며 `409 JOB_APPLICATION_4091`을 반환한다.

단계 변경은 공고 정보 및 세 탭 저장과 같은 트랜잭션에서 처리한다. 저장 실패 시 단계와 양쪽 컬럼의 순서 변경도 롤백한다.
카드 등록·이동과 같은 사용자 잠금 및 대상 컬럼 잠금을 적용한다.

기존 전체 저장 요청에 다음 필드를 추가하면 된다.

```json
{
  "stage": "INTERVIEW"
}
```

위 예시는 추가 필드만 보여주며, 실제 요청에는 기존 필수 정보와 조회 응답의 `revision`을 담은 `expectedRevision`도 포함해야 한다.

## 단계별 일정 저장 (#402)

Figma의 단계별 일정 입력을 위해 상세 요청·응답에 `schedule`을 추가했다. 날짜가 지나거나
상세에서 단계를 변경해도 구조화된 일정·결과를 유지한다. 일정 데이터 저장은 상세 PUT으로
수행하며, 단계 이동 시 자동 날짜 기록과 배지·대표 면접 선택은 #403에서 연결한다.
[Figma 일정 정의](https://www.figma.com/design/WWLdnxNs9Gv4wpNWEFZI6z?node-id=344-920)

| 필드 | 형식 | 저장 규칙 |
| --- | --- | --- |
| `schedule.deadlineAt` | ISO LocalDateTime | 기존 루트 `deadlineAt`과 같은 컬럼. 서울 기준 벽시계 시각 |
| `schedule.appliedOn` | YYYY-MM-DD | 지원 완료일. 미입력 허용 |
| `schedule.resultAnnouncementOn` | YYYY-MM-DD | 결과 발표일. 결과 변경만으로 삭제하지 않음 |
| `schedule.finalOutcome` | PENDING / PASSED / REJECTED | 기본 PENDING. null 전달 시 PENDING으로 초기화 |
| `schedule.interviews` | 배열 | 복수 면접. interviewId, interviewOn, interviewTime, roundLabel |

면접은 `interviewOn`이 필수다. `interviewTime`은 선택 로컬 시간(HH:mm:ss), `roundLabel`은
최대 100자의 선택 자유 입력이다. 날짜·시간 해석은 Asia/Seoul 기준이며 UTC 변환을 수행하지 않는다.
시간 미입력을 자정으로 채우지 않는다.

`schedule` 생략·null·빈 객체는 구조화된 일정 변경 없이 처리한다. 각 scalar 필드 생략은 보존,
명시적 null은 삭제다. `interviews` 생략은 보존하며 배열 전달은 전체 면접 목록 교체,
빈 배열·null은 전체 삭제다. 한 건만 삭제하려면 유지할 면접 ID와 내용을 배열에 전달한다.
기존 ID를 전달하면 ID가 유지되며, 신규 행은 ID를 생략한다. 다른 공고의 면접 ID와 중복 ID,
날짜 없는 면접·null 면접 항목은 400이다.

구 클라이언트의 루트 `deadlineAt` 값도 계속 받는다. 루트 값의 생략·null은 기존 마감일을
보존하므로 명시적 삭제는 `schedule.deadlineAt: null`로 요청한다. 두 위치에 값을 주면
`schedule.deadlineAt`이 우선한다. 루트 `currentAt`·`currentLabel`은 기존 상세 저장 계약을
유지하며 새 일정으로 추정 이전하지 않는다. 다른 상세 필드와 자식 목록의 기존 전체 저장 계약은
앞 절을 따른다.

예시 요청은 다음과 같다.

```json
{
  "companyName": "기업",
  "postingName": "백엔드 채용",
  "jobTitle": "백엔드 개발자",
  "expectedRevision": 2,
  "schedule": {
    "appliedOn": "2026-12-07",
    "resultAnnouncementOn": "2026-12-30",
    "finalOutcome": "PENDING",
    "interviews": [
      {"interviewOn": "2026-12-10", "interviewTime": "14:30:00", "roundLabel": "1차"},
      {"interviewOn": "2026-12-15", "roundLabel": "최종"}
    ]
  }
}
```

저장 응답과 GET의 `schedule.interviews[].interviewId`를 다음 수정에 사용한다.
조회 revision을 `expectedRevision`으로 전달하며, 일정 수정도 상세 revision을 한 번 올린다.
충돌·검증·소유권 오류 시 요청 전체가 롤백된다.

DDL은 `V202612071200__add_job_application_schedules.sql`과 `schema.sql`에 반영했다.
기존 마감일·자유 형식 일정은 보존하고, 기존 행의 새 결과 상태는 PENDING으로 초기화한다.
공고 영구 삭제 시 연결 면접도 함께 삭제한다.
