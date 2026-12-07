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

상세 조회와 저장 응답의 `revision`을 다음 요청의 `expectedRevision`으로 전달한다. 서버의 revision과 다르면 `409 JOB_APPLICATION_4091`을 반환한다. revision은 상세 저장 및 단계 이동 시 지원 완료일 자동 기록으로 내용이 변경될 때 오른다. 순서만 변경하거나 기존 지원일을 보존한 단계 이동·보관·복원은 revision을 올리지 않는다.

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
수행한다. 단계 이동 자동 날짜 기록과 배지·대표 면접 선택은 아래 #403 규칙을 따른다.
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

## 단계 이동 자동 지원일 및 일정 배지 (#403)

다른 단계에서 DOCUMENT로 진입할 때 `appliedOn`이 비어 있으면 서울 기준 오늘 날짜를 기록한다.
기존 지원일은 유지한다. DOCUMENT 안에서의 재정렬이나 같은 단계 저장은 날짜를 자동 기록하지
않으므로 사용자가 날짜를 삭제한 상태를 유지할 수 있다. 다른 단계로 나갔다가 다시 DOCUMENT로
진입하면 빈 지원일을 다시 채운다. 상세 저장에서 날짜를 함께 입력하면 해당 날짜가 우선하며,
DOCUMENT로 진입하면서 null을 전달한 경우에는 빈 날짜 자동 기록 규칙을 적용한다.

보드 `PATCH /position`과 상세 PUT은 같은 규칙을 사용한다. 보드 이동에서 지원일을 새로 기록하면
revision이 1 증가한다. 상세 PUT은 날짜 자동 기록을 포함해 전체 요청에서 revision이 1 증가한다.
다른 단계의 일정·결과는 보존하며, 날짜 경과로 단계를 자동 변경하지 않는다.

단계 이동 토스트의 되돌리기는 이동 응답의 revision을 expectedRevision으로 고정한 상세 PUT으로
처리한다. 최신 GET의 revision으로 교체하지 않는다. 이전 stage와 변경 전 appliedOn을 함께
전달하며, DOCUMENT 이외의 단계로 되돌릴 때 이동 전 날짜가 없었다면
`schedule.appliedOn: null`을 전달한다. 이동 이후 중간 편집으로 revision이 변경됐다면 409가
발생하고, 그 편집에서 저장한 appliedOn을 덮어쓰지 않는다.

지원일이 없는 DOCUMENT 상태로 되돌릴 때는 단일 PUT으로 복원할 수 없다. DOCUMENT 진입 시
`moveToEnd`가 `schedule.appliedOn: null`도 오늘 날짜로 자동 기록하기 때문이다. 먼저 이동
응답에 고정한 expectedRevision으로 DOCUMENT 복귀를 PUT한다. 성공 응답에서 반환된 revision을
사용해 같은 DOCUMENT 단계에서 `schedule.appliedOn: null`을 다시 PUT하여 날짜를 삭제한다.
두 요청 사이에 다른 편집이 있으면 두 번째 요청도 409로 거절되며, 최신 GET revision으로 바꿔
자동 재시도하지 않는다. DOCUMENT 이외의 단계 복원은 위의 단일 PUT 절차를 따른다.

단순히 이전 단계로 다시 이동하는 동작은 일정을 보존하므로 실행 취소와 구분한다.

상세 GET·PUT과 보드 카드 응답에 같은 `scheduleBadge`를 제공한다.

| code | text | 기준 |
| --- | --- | --- |
| DEADLINE_UPCOMING / DEADLINE_TODAY / DEADLINE_PASSED | D-n / D-Day / 마감 지남 | 지원예정의 마감일. 시각을 제외한 서울 날짜 단위 |
| DEADLINE_MISSING | 기한 미정 | 지원예정의 마감일 없음 |
| APPLIED / APPLIED_DATE_MISSING | MM.DD 지원 완료 / 지원 완료 | 서류지원의 지원일 유무 |
| INTERVIEW / INTERVIEW_MISSING | {차수} 면접 또는 면접 / 일정 미정 | 대표 면접 또는 면접 없음 |
| RESULT_ANNOUNCEMENT / RESULT_PENDING | MM.DD 결과 발표 / 결과 대기 | 진행완료·대기 상태의 발표일 유무 |
| PASSED / REJECTED | 최종 합격 / 불합격 | 진행완료의 결과 |

`date`는 배지의 대표 날짜, `time`·`interviewId`는 선택된 면접의 선택 시간과 ID다.
면접은 오늘을 포함한 미래 날짜 중 가장 빠른 일자를 선택하며 모두 과거라면 가장 최근 일자를
선택한다. 같은 날짜는 면접 ID 오름차순으로 선택해 결과를 고정했다. 선택 시간은 대표 면접의
날짜 판정에 사용하지 않는다.

지원일·발표일의 날짜 문구는 만 1년 이상이면 작년, 만 2년 이상이면 N년 전으로 표시한다.
`tooltipDate`는 지원예정·면접 및 상대 연도 표기가 적용된 지원일·발표일에 제공한다.
Figma에서 제안으로 남은 최종 합격 호버는 별도로 활성화하지 않았다.

`inputSuggested`는 면접 일정이 없거나, 진행완료·결과 대기이면서 발표일도 없을 때 true다.
프론트는 단계 이동 직후 이 값을 이용해 입력 팝오버를 제안할 수 있다. 입력을 나중으로 미뤄도
이동과 저장은 허용한다. 결과 값은 진행완료에서만 배지에 표시하며 다른 단계에서도 저장값은 보존한다.
