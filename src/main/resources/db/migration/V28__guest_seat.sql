-- 게스트 플레이어 + 이어받기 (2단계). 기획: docs/plans/room-seat.md 「2단계」, docs/plans/guest-player.md
--
-- 게스트는 회원 없이 이름만 있는 게임방 자리(room_member)다. 경기·점수·시즌 순위가 이미 자리를 가리키므로(V27)
-- 게스트도 회원과 똑같이 기록되고 점수가 쌓인다.
--   회원 자리: member_id 있음
--   나간 자리: member_id 없음, left_at 있음
--   게스트 자리: member_id 없음, left_at 없음, guest_name 있음
-- 이어받기를 승인하면 게스트 자리의 member_id를 요청한 회원으로 채운다. 경기·점수·시즌 순위 줄은 그대로다.
-- guest_name은 「원래 게스트」 기록으로 남긴다.
--
-- 운영은 Flyway가 돌지 않는다. 이 파일을 SQL Editor에서 그대로 실행한다. 두 번 실행해도 결과가 같다.

ALTER TABLE room_member ADD COLUMN IF NOT EXISTS guest_name VARCHAR(20);
-- 회원 탈퇴는 member 행을 지우므로 사람을 가리키는 칸에 FK를 두지 않는다 (recorded_by_member_id와 같다)
ALTER TABLE room_member ADD COLUMN IF NOT EXISTS created_by_member_id BIGINT;

-- 이어받기 전 게스트끼리는 게임방 안에서 이름이 겹치지 않는다
CREATE UNIQUE INDEX IF NOT EXISTS uq_room_member_guest_name
    ON room_member (room_id, lower(guest_name))
    WHERE member_id IS NULL AND left_at IS NULL AND guest_name IS NOT NULL;

CREATE TABLE IF NOT EXISTS guest_claim (
    guest_claim_id        BIGSERIAL PRIMARY KEY,
    -- 게임방을 지우면 자리와 함께 지워진다
    guest_room_member_id  BIGINT      NOT NULL REFERENCES room_member (id) ON DELETE CASCADE,
    requester_member_id   BIGINT      NOT NULL,
    status                VARCHAR(16) NOT NULL,
    created_at            TIMESTAMP   NOT NULL DEFAULT (NOW() AT TIME ZONE 'UTC'),
    decided_at            TIMESTAMP,
    decided_by_member_id  BIGINT
);

-- 게스트 1명당 대기 요청은 1건
CREATE UNIQUE INDEX IF NOT EXISTS uq_guest_claim_pending
    ON guest_claim (guest_room_member_id) WHERE status = 'PENDING';

CREATE INDEX IF NOT EXISTS idx_guest_claim_requester
    ON guest_claim (requester_member_id);

ALTER TABLE guest_claim ENABLE ROW LEVEL SECURITY;
