package com.board_game_back.Repository;

import com.board_game_back.Entity.EventName;
import com.board_game_back.Entity.UserEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserEventRepository extends JpaRepository<UserEvent, Long> {

    boolean existsByMemberIdAndCommunityIdAndEventName(Long memberId, Long communityId, EventName eventName);

    /**
     * 탈퇴하는 회원의 행동 기록을 지운다. 로그인 전 기록(memberId NULL)도 같은 기기(anonId)면 함께 지우되,
     * 다른 회원도 쓴 기기면 누구 것인지 알 수 없어 남긴다.
     */
    @Modifying
    @Query("""
        DELETE FROM UserEvent e
        WHERE e.memberId = :memberId
           OR (e.memberId IS NULL
               AND EXISTS (SELECT 1 FROM UserEvent mine WHERE mine.anonId = e.anonId AND mine.memberId = :memberId)
               AND NOT EXISTS (SELECT 1 FROM UserEvent other WHERE other.anonId = e.anonId AND other.memberId <> :memberId))
        """)
    void deleteByWithdrawnMember(@Param("memberId") Long memberId);
}
