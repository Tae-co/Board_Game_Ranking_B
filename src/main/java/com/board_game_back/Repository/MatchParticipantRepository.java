package com.board_game_back.Repository;

import com.board_game_back.Entity.MatchParticipant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MatchParticipantRepository extends JpaRepository<MatchParticipant, Long> {

    /**
     * 회원 탈퇴: 게임방이 없는 옛 경기 줄(자리 없음)만 옛 member_id 칸으로 남아 있다 (V27). 그 줄을 지운다.
     * 게임방이 있는 줄은 자리를 가리키고, 나가기가 자리를 익명으로 만든다.
     * 앞서 나간 자리를 먼저 반영하고, 탈퇴자를 가리키는 엔티티가 메모리에 남지 않게 비운다 (이어서 회원을 지운다).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM match_participant WHERE member_id = :memberId AND room_member_id IS NULL", nativeQuery = true)
    void deleteRoomlessByMemberId(@Param("memberId") Long memberId);

    /** 게임방 나가기: 이 자리에 경기 기록이 있는지. 없으면 자리를 지우고, 있으면 익명으로 남긴다 */
    boolean existsByRoomMember_Id(Long roomMemberId);

    /** 게스트 목록의 판 수·마지막 판: [자리 id, 판 수, 마지막 판] */
    @Query("""
        SELECT mp.roomMember.id, COUNT(mp), MAX(mp.matchRecord.playedAt) FROM MatchParticipant mp
        WHERE mp.roomMember.id IN :seatIds
        GROUP BY mp.roomMember.id
        """)
    List<Object[]> countAndLastPlayedBySeats(@Param("seatIds") java.util.Collection<Long> seatIds);

    /** 커뮤니티 방들에서 회원별 경기 수. 소유자가 탈퇴할 때 다음 소유자를 고른다. 나간 자리는 회원이 없어 빠진다 */
    @Query("""
        SELECT rm.member.id, COUNT(mp) FROM MatchParticipant mp JOIN mp.roomMember rm
        WHERE mp.matchRecord.room.communityId = :communityId AND rm.member IS NOT NULL
        GROUP BY rm.member.id
        """)
    List<Object[]> countByMemberInCommunity(@Param("communityId") Long communityId);

    /** 방에서 회원별 경기 수. 방장이 나갈 때 다음 방장을 고른다. */
    @Query("""
        SELECT rm.member.id, COUNT(mp) FROM MatchParticipant mp JOIN mp.roomMember rm
        WHERE mp.matchRecord.room.id = :roomId AND rm.member IS NOT NULL
        GROUP BY rm.member.id
        """)
    List<Object[]> countByMemberInRoom(@Param("roomId") Long roomId);

    // ── 랭킹 표의 순위 분포 ──
    // 승/패만으로는 "2등 15번"과 "꼴등 15번"이 같은 15패로 보인다. 점수는 순위 전체를 반영하니
    // 순위별 횟수를 같이 보여줘야 점수가 납득된다.

    @Query("""
        SELECT mp.roomMember.id, mp.placement, COUNT(mp)
        FROM MatchParticipant mp
        WHERE mp.matchRecord.room.id = :roomId AND mp.matchRecord.boardGame.id = :boardGameId
          AND mp.matchRecord.playedAt >= :from AND mp.matchRecord.playedAt < :to
        GROUP BY mp.roomMember.id, mp.placement
        """)
    List<Object[]> countPlacementsBySeat(
        @Param("roomId") Long roomId, @Param("boardGameId") Long boardGameId,
        @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /**
     * 자리(room_member id)별 순위 횟수. 인덱스 0 = 1등. from·to가 null이면 그쪽 경계 없음.
     * 모든 목록을 이 범위의 최하위 순위까지 0으로 채운다 — 프론트는 한 페이지씩 받으므로
     * 페이지마다 칸 수가 달라지지 않게 서버가 길이를 맞춘다.
     */
    default Map<Long, List<Integer>> placementCountsBySeat(
        Long roomId, Long boardGameId, LocalDateTime from, LocalDateTime to) {
        Map<Long, List<Integer>> counts = new HashMap<>();
        for (Object[] row : countPlacementsBySeat(roomId, boardGameId,
                from != null ? from : LocalDateTime.of(1970, 1, 1, 0, 0),
                to != null ? to : LocalDateTime.of(9999, 1, 1, 0, 0))) {
            int placement = ((Number) row[1]).intValue();
            if (placement < 1) continue;
            List<Integer> list = counts.computeIfAbsent((Long) row[0], id -> new ArrayList<>());
            while (list.size() < placement) list.add(0);
            list.set(placement - 1, ((Number) row[2]).intValue());
        }
        int maxPlace = counts.values().stream().mapToInt(List::size).max().orElse(0);
        for (List<Integer> list : counts.values()) {
            while (list.size() < maxPlace) list.add(0);
        }
        return counts;
    }
}
