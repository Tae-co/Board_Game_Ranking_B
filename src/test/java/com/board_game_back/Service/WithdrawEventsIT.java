package com.board_game_back.Service;

import static org.assertj.core.api.Assertions.assertThat;

import com.board_game_back.Entity.BoardGame;
import com.board_game_back.Entity.EventName;
import com.board_game_back.Entity.MatchRecord;
import com.board_game_back.Entity.Member;
import com.board_game_back.Entity.UserEvent;
import com.board_game_back.Repository.BoardGameRepository;
import com.board_game_back.Repository.MatchRecordRepository;
import com.board_game_back.Repository.MemberRepository;
import com.board_game_back.Repository.UserEventRepository;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/** 탈퇴하면 행동 기록과 기록자 번호가 남지 않는지 — 실제 DB(로컬 Supabase)로 확인하고 롤백한다. */
@SpringBootTest(properties = "jwt.secret=test-only-secret-not-for-production")
@Transactional
class WithdrawEventsIT {

    @Autowired RoomService roomService;
    @Autowired MemberRepository memberRepository;
    @Autowired UserEventRepository userEventRepository;
    @Autowired MatchRecordRepository matchRecordRepository;
    @Autowired BoardGameRepository boardGameRepository;
    @Autowired EntityManager em;

    private Long member() {
        return memberRepository.save(Member.builder().nickname("t" + UUID.randomUUID().toString().substring(0, 8)).build()).getId();
    }

    private Long event(Long memberId, String anonId) {
        return userEventRepository.save(UserEvent.builder()
            .memberId(memberId).anonId(anonId).eventName(EventName.APP_OPENED).build()).getId();
    }

    @Test
    void 탈퇴하면_본인_기록은_지워지고_남의_기록은_남는다() {
        Long leaver = member();
        Long other = member();
        String own = UUID.randomUUID().toString();
        String shared = UUID.randomUUID().toString();
        Long mine = event(leaver, own);
        Long mineBeforeLogin = event(null, own);
        Long mineOnShared = event(leaver, shared);
        Long others = event(other, shared);
        Long unknownOnShared = event(null, shared);
        Long stranger = event(null, UUID.randomUUID().toString());
        Long noDevice = event(null, null);
        BoardGame game = boardGameRepository.findAll().get(0);
        Long match = matchRecordRepository.save(MatchRecord.builder().boardGame(game).recordedByMemberId(leaver).build()).getId();
        Long othersMatch = matchRecordRepository.save(MatchRecord.builder().boardGame(game).recordedByMemberId(other).build()).getId();
        em.flush();

        roomService.deleteMember(leaver);
        em.flush();
        em.clear();

        assertThat(memberRepository.existsById(leaver)).isFalse();
        assertThat(userEventRepository.findAllById(java.util.List.of(mine, mineBeforeLogin, mineOnShared))).isEmpty();
        assertThat(userEventRepository.findAllById(java.util.List.of(others, unknownOnShared, stranger, noDevice))).hasSize(4);
        assertThat(matchRecordRepository.findById(match).orElseThrow().getRecordedByMemberId()).isNull();
        assertThat(matchRecordRepository.findById(othersMatch).orElseThrow().getRecordedByMemberId()).isEqualTo(other);
    }
}
