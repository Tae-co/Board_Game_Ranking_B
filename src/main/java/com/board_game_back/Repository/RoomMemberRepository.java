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

    /** 이어받기 전 게스트 자리. 추가한 순서 */
    @Query("""
        SELECT rm FROM RoomMember rm
        WHERE rm.room.id = :roomId AND rm.member IS NULL AND rm.leftAt IS NULL AND rm.guestName IS NOT NULL
        ORDER BY rm.id
        """)
    List<RoomMember> findGuestsByRoomId(@Param("roomId") Long roomId);

    @Query("""
        SELECT COUNT(rm) > 0 FROM RoomMember rm
        WHERE rm.room.id = :roomId AND rm.member IS NULL AND rm.leftAt IS NULL AND LOWER(rm.guestName) = LOWER(:name)
        """)
    boolean existsGuestName(@Param("roomId") Long roomId, @Param("name") String name);

    /** 이 게임방 지금 멤버 중 같은 닉네임(대소문자 무시)이 있는지 */
    @Query("""
        SELECT COUNT(rm) > 0 FROM RoomMember rm
        WHERE rm.room.id = :roomId AND rm.member IS NOT NULL AND LOWER(rm.member.nickname) = LOWER(:name)
        """)
    boolean existsMemberNickname(@Param("roomId") Long roomId, @Param("name") String name);

    /** 게임방 인원 수. 나간 자리·게스트는 세지 않는다 */
    @Query("""
        SELECT rm.room.id, COUNT(rm)
        FROM RoomMember rm
        WHERE rm.room.id IN :roomIds AND rm.leftAt IS NULL AND rm.member IS NOT NULL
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
