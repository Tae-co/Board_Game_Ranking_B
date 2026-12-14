package com.board_game_back.Repository;

import com.board_game_back.Entity.RoomMember;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoomMemberRepository extends JpaRepository<RoomMember, Long> {

    @Query("SELECT rm FROM RoomMember rm JOIN FETCH rm.room WHERE rm.member.id = :memberId")
    List<RoomMember> findByMemberId(@Param("memberId") Long memberId);

    /** 지금 멤버만. 나간 자리(left_at 있음)는 게임방 멤버 목록·인원 수에 안 나온다 */
    @Query("SELECT rm FROM RoomMember rm JOIN FETCH rm.member WHERE rm.room.id = :roomId AND rm.leftAt IS NULL")
    List<RoomMember> findByRoomId(@Param("roomId") Long roomId);

    /** 응답에 이름을 붙일 자리들. 나간 자리는 회원이 없다 */
    @Query("SELECT rm FROM RoomMember rm LEFT JOIN FETCH rm.member WHERE rm.id IN :ids")
    List<RoomMember> findAllWithMemberByIdIn(@Param("ids") Collection<Long> ids);

    Optional<RoomMember> findByRoomIdAndMemberId(Long roomId, Long memberId);

    @Query("""
        SELECT rm.room.id, COUNT(rm)
        FROM RoomMember rm
        WHERE rm.room.id IN :roomIds AND rm.leftAt IS NULL
        GROUP BY rm.room.id
        """)
    List<Object[]> countByRoomIds(@Param("roomIds") Collection<Long> roomIds);

    @Query("""
        SELECT rm.room.id
        FROM RoomMember rm
        WHERE rm.member.id = :memberId
          AND rm.room.id IN :roomIds
        """)
    List<Long> findJoinedRoomIds(@Param("memberId") Long memberId, @Param("roomIds") Collection<Long> roomIds);
}
