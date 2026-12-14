-- 게임방 자리(room_member) 기준으로 전환 — 1단계. 기획: docs/plans/room-seat.md (decision-log 42)
--
-- 경기 참가 줄·게임방 점수·시즌 순위가 member 대신 room_member(게임방 자리)를 가리킨다.
-- 게임방을 나가면 자리를 지우지 않고 left_at을 적고 member_id를 비운다(익명 「나간 멤버 #자리id」).
-- 「나간 멤버 #id」 가짜 계정(member.role = 'LEFT')은 자리로 옮긴 뒤 지운다.
-- 번호: boardgame-cafe(매장) 브랜치가 V20~V26을 쓴다. dev에는 V19 다음이 비지만 Flyway는 빈 번호를 허용한다.
--
-- 운영은 Flyway가 돌지 않는다. SQL Editor에서 나눠 실행한다:
--   PART A  → 백엔드 배포 전. 칸 추가·자리 만들기·채우기만 한다. FK가 없어 옛 백엔드도 그대로 동작한다
--   PART B  → 새 백엔드 배포 직후. 그 사이 옛 백엔드가 쓴 줄을 다시 채우고, 익명화·FK·NOT NULL을 건다
-- 로컬은 Flyway가 파일 전체를 한 번에 실행한다. 두 PART 모두 여러 번 실행해도 결과가 같다.

-- ═══════════════════════════ PART A ═══════════════════════════

ALTER TABLE room_member ADD COLUMN IF NOT EXISTS left_at TIMESTAMP;
ALTER TABLE room_member ALTER COLUMN member_id DROP NOT NULL;

ALTER TABLE match_participant  ADD COLUMN IF NOT EXISTS room_member_id BIGINT;
ALTER TABLE player_game_rating ADD COLUMN IF NOT EXISTS room_member_id BIGINT;
ALTER TABLE season_rank_snapshot ADD COLUMN IF NOT EXISTS room_member_id BIGINT;

-- 새 백엔드는 옛 member_id 칸을 쓰지 않는다
ALTER TABLE match_participant  ALTER COLUMN member_id DROP NOT NULL;
ALTER TABLE player_game_rating ALTER COLUMN member_id DROP NOT NULL;
ALTER TABLE season_rank_snapshot ALTER COLUMN member_id DROP NOT NULL;

-- ── 채우기 (PART B에서 한 번 더 실행) ──
-- 옛 백엔드가 그 사이 자리를 지웠으면(방 나가기·탈퇴) 가리키던 자리가 없다 → 비우고 다시 채운다
UPDATE match_participant  SET room_member_id = NULL
 WHERE room_member_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM room_member rm WHERE rm.id = room_member_id);
UPDATE player_game_rating SET room_member_id = NULL
 WHERE room_member_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM room_member rm WHERE rm.id = room_member_id);
UPDATE season_rank_snapshot SET room_member_id = NULL
 WHERE room_member_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM room_member rm WHERE rm.id = room_member_id);

-- 기록은 있는데 지금 자리가 없는 (게임방, 회원) = 나간 사람. 가짜 계정과 실명으로 남은 나간 기록 둘 다.
-- 자리를 새로 만들되 익명(member_id NULL)이라 다시 찾을 수 없으므로, 자리 id를 먼저 받아 이 표에 적어 둔다.
CREATE TEMP TABLE IF NOT EXISTS left_seat_map (room_id BIGINT, member_id BIGINT, seat_id BIGINT, left_at TIMESTAMP);
TRUNCATE left_seat_map;

INSERT INTO left_seat_map (room_id, member_id)
SELECT DISTINCT x.room_id, x.member_id FROM (
    SELECT mr.room_id, mp.member_id
      FROM match_participant mp JOIN match_record mr ON mr.match_record_id = mp.match_record_id
     WHERE mp.room_member_id IS NULL AND mr.room_id IS NOT NULL AND mp.member_id IS NOT NULL
    UNION
    SELECT p.room_id, p.member_id FROM player_game_rating p
     WHERE p.room_member_id IS NULL AND p.room_id IS NOT NULL AND p.member_id IS NOT NULL
    UNION
    SELECT s.room_id, s.member_id FROM season_rank_snapshot s
     WHERE s.room_member_id IS NULL AND s.member_id IS NOT NULL
) x
WHERE NOT EXISTS (SELECT 1 FROM room_member rm WHERE rm.room_id = x.room_id AND rm.member_id = x.member_id)
  AND EXISTS (SELECT 1 FROM room r WHERE r.id = x.room_id);

-- 나간 시각을 모르므로 그 게임방에서 그 사람의 마지막 경기 시각, 경기가 없으면 지금
UPDATE left_seat_map l SET
    seat_id = nextval(pg_get_serial_sequence('room_member', 'id')),
    left_at = COALESCE((SELECT MAX(mr.played_at) FROM match_participant mp
                          JOIN match_record mr ON mr.match_record_id = mp.match_record_id
                         WHERE mr.room_id = l.room_id AND mp.member_id = l.member_id), NOW());

INSERT INTO room_member (id, room_id, member_id, role, left_at)
SELECT seat_id, room_id, NULL, 'MEMBER', left_at FROM left_seat_map;

-- 지금 자리 우선, 없으면 방금 만든 나간 자리
UPDATE match_participant mp SET room_member_id = COALESCE(
        (SELECT rm.id FROM room_member rm WHERE rm.room_id = mr.room_id AND rm.member_id = mp.member_id),
        (SELECT l.seat_id FROM left_seat_map l WHERE l.room_id = mr.room_id AND l.member_id = mp.member_id))
  FROM match_record mr
 WHERE mr.match_record_id = mp.match_record_id AND mp.room_member_id IS NULL AND mr.room_id IS NOT NULL;

UPDATE player_game_rating p SET room_member_id = COALESCE(
        (SELECT rm.id FROM room_member rm WHERE rm.room_id = p.room_id AND rm.member_id = p.member_id),
        (SELECT l.seat_id FROM left_seat_map l WHERE l.room_id = p.room_id AND l.member_id = p.member_id))
 WHERE p.room_member_id IS NULL;

UPDATE season_rank_snapshot s SET room_member_id = COALESCE(
        (SELECT rm.id FROM room_member rm WHERE rm.room_id = s.room_id AND rm.member_id = s.member_id),
        (SELECT l.seat_id FROM left_seat_map l WHERE l.room_id = s.room_id AND l.member_id = s.member_id))
 WHERE s.room_member_id IS NULL;
-- ── 채우기 끝 ──

-- ═══════════════════════════ PART B ═══════════════════════════
-- (운영: 새 백엔드 배포 직후, 위 "채우기" 블록을 한 번 더 실행한 다음 아래를 실행)

-- 확인: 게임방이 있는 경기 줄·점수·순위에 자리가 비면 안 된다. 하나라도 있으면 여기서 멈춘다
DO $$
DECLARE missing BIGINT;
BEGIN
    SELECT (SELECT COUNT(*) FROM match_participant mp JOIN match_record mr ON mr.match_record_id = mp.match_record_id
             WHERE mr.room_id IS NOT NULL AND mp.room_member_id IS NULL)
         + (SELECT COUNT(*) FROM player_game_rating WHERE room_member_id IS NULL)
         + (SELECT COUNT(*) FROM season_rank_snapshot WHERE room_member_id IS NULL)
      INTO missing;
    IF missing > 0 THEN
        RAISE EXCEPTION 'room_member_id가 빈 줄 %개 — 채우기 블록을 다시 실행하세요', missing;
    END IF;
END $$;

-- 옛 member_id 칸은 더 읽지도 쓰지도 않는다. 자리로 옮긴 줄은 비워서 나간 자리를 완전히 익명으로 만든다.
-- 게임방이 없는 옛 경기 줄(2026-12 운영 6판 8줄, 어디에도 안 보임)만 member_id로 남는다 — 탈퇴 때 그 칸으로 지운다
UPDATE match_participant  SET member_id = NULL WHERE room_member_id IS NOT NULL AND member_id IS NOT NULL;
UPDATE player_game_rating SET member_id = NULL WHERE member_id IS NOT NULL;
UPDATE season_rank_snapshot SET member_id = NULL WHERE member_id IS NOT NULL;

-- 옛 칸의 FK·UNIQUE는 이름이 환경마다 달라(Hibernate가 만든 이름) 찾아서 지운다
DO $$
DECLARE c RECORD;
BEGIN
    FOR c IN
        SELECT con.conrelid::regclass AS tbl, con.conname
          FROM pg_constraint con
          JOIN pg_attribute a ON a.attrelid = con.conrelid AND a.attnum = ANY (con.conkey)
         WHERE con.contype = 'f'
           AND con.conrelid IN ('match_participant'::regclass, 'player_game_rating'::regclass)
           AND a.attname = 'member_id'
    LOOP
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', c.tbl, c.conname);
    END LOOP;
END $$;

DROP INDEX IF EXISTS uq_season_rank_snapshot;
DROP INDEX IF EXISTS uq_season_rank_snapshot_room_season;
DROP INDEX IF EXISTS idx_season_rank_snapshot_member;

-- 「나간 멤버」 가짜 계정: 가리키는 줄이 없어졌으니 지운다
DELETE FROM member m
 WHERE m.role = 'LEFT'
   AND NOT EXISTS (SELECT 1 FROM match_participant mp WHERE mp.member_id = m.member_id)
   AND NOT EXISTS (SELECT 1 FROM room_member rm WHERE rm.member_id = m.member_id);

-- 새 칸의 제약
ALTER TABLE player_game_rating  ALTER COLUMN room_member_id SET NOT NULL;
ALTER TABLE season_rank_snapshot ALTER COLUMN room_member_id SET NOT NULL;
-- match_participant는 게임방 없는 옛 줄 때문에 NULL을 허용한다

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_match_participant_room_member') THEN
        ALTER TABLE match_participant ADD CONSTRAINT fk_match_participant_room_member
            FOREIGN KEY (room_member_id) REFERENCES room_member (id);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_player_game_rating_room_member') THEN
        ALTER TABLE player_game_rating ADD CONSTRAINT fk_player_game_rating_room_member
            FOREIGN KEY (room_member_id) REFERENCES room_member (id);
    END IF;
END $$;
-- season_rank_snapshot은 지금처럼 FK를 두지 않는다 — 게임방을 지워도 스냅샷은 남는다 (V16과 같음)

CREATE INDEX IF NOT EXISTS idx_match_participant_room_member ON match_participant (room_member_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_player_game_rating_seat_game ON player_game_rating (room_member_id, board_game_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_season_rank_snapshot_seat
    ON season_rank_snapshot (room_season_id, board_game_id, room_member_id);
CREATE INDEX IF NOT EXISTS idx_season_rank_snapshot_seat ON season_rank_snapshot (room_member_id);
