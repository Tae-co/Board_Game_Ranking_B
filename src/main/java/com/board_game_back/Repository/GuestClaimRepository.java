package com.board_game_back.Repository;

import com.board_game_back.Entity.GuestClaim;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GuestClaimRepository extends JpaRepository<GuestClaim, Long> {

    /** 처리할 요청. 오래된 것부터 */
    @Query("""
        SELECT c FROM GuestClaim c JOIN FETCH c.guestSeat g
        WHERE g.room.id = :roomId AND c.status = com.board_game_back.Entity.GuestClaim.Status.PENDING
        ORDER BY c.id
        """)
    List<GuestClaim> findPendingByRoomId(@Param("roomId") Long roomId);

    /** 내가 이 게임방에 보낸 요청. 최신순 */
    @Query("""
        SELECT c FROM GuestClaim c JOIN FETCH c.guestSeat g
        WHERE g.room.id = :roomId AND c.requesterMemberId = :memberId
        ORDER BY c.id DESC
        """)
    List<GuestClaim> findByRoomIdAndRequester(@Param("roomId") Long roomId, @Param("memberId") Long memberId);

    /** 대기 요청이 있는 게스트 자리들 */
    @Query("""
        SELECT c.guestSeat.id FROM GuestClaim c
        WHERE c.guestSeat.id IN :seatIds AND c.status = com.board_game_back.Entity.GuestClaim.Status.PENDING
        """)
    List<Long> findPendingSeatIds(@Param("seatIds") Collection<Long> seatIds);

    /** 커뮤니티 로비 게임방 카드의 "요청 N" */
    @Query("""
        SELECT c.guestSeat.room.id, COUNT(c) FROM GuestClaim c
        WHERE c.guestSeat.room.id IN :roomIds AND c.status = com.board_game_back.Entity.GuestClaim.Status.PENDING
        GROUP BY c.guestSeat.room.id
        """)
    List<Object[]> countPendingByRoomIds(@Param("roomIds") Collection<Long> roomIds);
}
