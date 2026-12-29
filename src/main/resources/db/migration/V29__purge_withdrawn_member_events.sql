-- 이미 탈퇴한 회원의 행동 기록과 회원 번호를 지운다. 앞으로의 탈퇴는 RoomService.deleteMember가 처리한다.

-- 로그인 전 기록: 탈퇴한 회원이 쓴 기기 것만. 지금 회원도 쓴 기기면 누구 것인지 알 수 없어 남긴다.
DELETE FROM user_event e
WHERE e.member_id IS NULL
  AND EXISTS (SELECT 1 FROM user_event g WHERE g.anon_id = e.anon_id AND g.member_id IS NOT NULL
              AND NOT EXISTS (SELECT 1 FROM member m WHERE m.member_id = g.member_id))
  AND NOT EXISTS (SELECT 1 FROM user_event a JOIN member m ON m.member_id = a.member_id WHERE a.anon_id = e.anon_id);

DELETE FROM user_event e
WHERE e.member_id IS NOT NULL
  AND e.event_name <> 'MEMBER_DELETED'
  AND NOT EXISTS (SELECT 1 FROM member m WHERE m.member_id = e.member_id);

-- 탈퇴 수는 세야 하므로 줄은 두고 회원 번호만 비운다
UPDATE user_event SET member_id = NULL WHERE event_name = 'MEMBER_DELETED' AND member_id IS NOT NULL;

UPDATE match_record r SET recorded_by_member_id = NULL
WHERE r.recorded_by_member_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM member m WHERE m.member_id = r.recorded_by_member_id);
