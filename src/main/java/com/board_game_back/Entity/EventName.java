package com.board_game_back.Entity;

/**
 * 수집하는 행동 이벤트. 화이트리스트다 — 여기 없는 이름은 기록되지 않는다.
 *
 * <p><b>설계 규칙:</b> 퍼널 단계는 반드시 {@code _STARTED}/{@code _COMPLETED} 쌍으로 둔다.
 * 분모(시도) 없이 분자(완료)만 쌓으면 전환율을 계산할 수 없다.
 *
 * <p>가입은 이벤트로 찍지 않는다. {@code member.created_at}이 이미 그 기록이다.
 *
 * <p><b>이름은 화면이 아니라 사용자의 의도를 가리켜야 한다.</b> 초기 설계의
 * {@code INVITE_SCREEN_OPENED}는 경로가 {@code /invite/:roomId}라는 이유로 붙은 이름이었지만,
 * 그 화면은 랭킹·매치기록·기록 시작이 모두 모인 그룹 로비다. 초대 의도로 읽으면
 * 바이럴 퍼널이 통째로 부풀려지므로 {@link #GROUP_LOBBY_OPENED}로 바로잡고,
 * 진짜 초대 의도는 {@link #INVITE_SHARED}로 따로 잡는다.
 */
public enum EventName {

    // 활성화 퍼널: 로그인 → 커뮤니티 → 방 → 첫 매치 기록
    LOGIN_STARTED,          // 퍼널 최상단의 분모. member.created_at은 성공한 가입만 남긴다
    COMMUNITY_CREATE_STARTED,
    COMMUNITY_CREATE_COMPLETED,
    COMMUNITY_JOIN_STARTED, // 초대코드 입력 화면에 도달했다. 이게 없으면 참가 실패가 안 보인다
    COMMUNITY_JOIN_COMPLETED,
    ROOM_CREATE_STARTED,
    ROOM_CREATE_COMPLETED,
    GROUP_LOBBY_OPENED,     // 그룹의 메인 화면. 앱에서 가장 많이 열리는 곳이다
    SCORE_SHEET_OPENED,     // 분모: 기록하려고 점수판을 열었다 (수정·조회·미리보기는 제외)
    MATCH_SUBMITTED,        // 분자: 끝까지 기록했다. 둘의 비가 게임별 이탈률
    ROOM_PULL_REFRESHED,    // 게임방 화면을 당겨서 새로고침했다. props.tab = group|matches|season

    // 제품 방향: 유저가 직접 만든 점수판이 곧 "다음에 기본 제공할 게임" 목록이다
    CUSTOM_GAME_CREATED,

    // 점수판 피드백: 헤더 의견 버튼 → 메일 앱 열기. 메일이 실제로 보내졌는지는 앱이 모른다
    SCORE_SHEET_FEEDBACK_OPENED,
    SCORE_SHEET_FEEDBACK_SENT,

    // 연습 가이드: 저장하지 않는 시뮬레이션이라 연습 중 다른 이벤트는 전부 버려진다.
    // 이 쌍만 통과시켜 "연습을 해 본 사람이 실제로 모임을 시작하는가"를 잰다
    PRACTICE_STARTED,
    PRACTICE_COMPLETED,     // 연습 마지막 단계에 도착했다 (중간에 나가기는 포함하지 않는다)

    // 바이럴 퍼널: 공유 → 초대받은 사람의 랜딩 → 가입
    INVITE_SHARED,          // 공유 시트를 실제로 띄웠다. 화면 진입이 아니라 행동이다
    INVITE_LANDING_OPENED,  // 초대받은 사람이 링크를 열었다 (로그인 전이라 member_id는 NULL)

    // 리텐션: 이게 없으면 "앱은 열었는데 아무것도 안 한 유저"를 영영 못 본다
    // props.launch = cold(프로세스 새로 시작) | resume(30분 이상 백그라운드 뒤 복귀)
    APP_OPENED,

    // 시즌제: 리셋이 리텐션 장치라는 주장을 검증할 유일한 근거다 (plan-season-reset §10).
    // SEASON_ROLLED_OVER가 없으면 "리셋이 언제 몇 명에게 일어났는지"의 분모를 만들 수 없다.
    SEASON_RESULT_OPENED,   // 시즌이 끝난 뒤 결과를 보러 들어갔다 (배너·헤더 경유)
    SEASON_PAST_VIEWED,     // 지난 시즌 순위표를 조회했다 — "기록은 영원히 남는다"를 실제로 쓰는가
    SEASON_ROLLED_OVER,     // 서버가 직접. 프론트가 관측할 수 없는 사건이다

    // 게스트 플레이어: 게스트 기록이 친구 가입 이유가 되는가 (docs/plans/guest-player.md 지표)
    // 추가 → 초대 공유 → 친구의 이어받기 요청 → 어드민 승인. props.guestId
    GUEST_ADDED,
    GUEST_INVITE_TAPPED,    // props.from = result(저장 직후 배너) | list(게스트 목록)
    GUEST_CLAIM_REQUESTED,
    GUEST_CLAIMED,          // 어드민이 승인했다 (어드민 기기에서 찍힌다)

    // 이탈: 탈퇴는 member 행을 하드 삭제하므로(RoomService.deleteMember) 흔적이 통째로
    // 사라진다. 회원의 user_event도 함께 지우므로, 회원 번호 없이 남기는 이 한 줄이 유일한 churn 기록이다.
    MEMBER_DELETED
}
