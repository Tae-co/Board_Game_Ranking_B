package com.board_game_back.Service;

import static org.assertj.core.api.Assertions.assertThat;

import com.board_game_back.DTO.MatchDto;
import com.board_game_back.Entity.BoardGame;
import com.board_game_back.Entity.Community;
import com.board_game_back.Entity.CommunityMember;
import com.board_game_back.Entity.Member;
import com.board_game_back.Entity.MemberRole;
import com.board_game_back.Entity.RatingType;
import com.board_game_back.Entity.Room;
import com.board_game_back.Entity.RoomMember;
import com.board_game_back.Entity.RoomSeason;
import com.board_game_back.Entity.SeasonRankSnapshot;
import com.board_game_back.Repository.BoardGameRepository;
import com.board_game_back.Repository.CommunityMemberRepository;
import com.board_game_back.Repository.CommunityRepository;
import com.board_game_back.Repository.MemberRepository;
import com.board_game_back.Repository.PlayerGameRatingRepository;
import com.board_game_back.Repository.RoomMemberRepository;
import com.board_game_back.Repository.RoomRepository;
import com.board_game_back.Repository.RoomSeasonRepository;
import com.board_game_back.Repository.SeasonRankSnapshotRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * 게임방 삭제 — 실제 DB(로컬 Supabase)로 확인한다. 시즌·지난 시즌 순위는 room_id에 FK가 없어 따로 지워야 한다.
 * 테스트 트랜잭션은 끝나면 롤백된다.
 */
@SpringBootTest(properties = "jwt.secret=test-only-secret-not-for-production")
@Transactional
class RoomDeleteSeasonIT {

    @Autowired RoomService roomService;
    @Autowired MatchService matchService;
    @Autowired RoomSeasonService roomSeasonService;
    @Autowired MemberRepository memberRepository;
    @Autowired CommunityRepository communityRepository;
    @Autowired CommunityMemberRepository communityMemberRepository;
    @Autowired BoardGameRepository boardGameRepository;
    @Autowired RoomRepository roomRepository;
    @Autowired RoomMemberRepository roomMemberRepository;
    @Autowired PlayerGameRatingRepository ratingRepository;
    @Autowired RoomSeasonRepository roomSeasonRepository;
    @Autowired SeasonRankSnapshotRepository snapshotRepository;
    @Autowired EntityManager em;

    @Test
    void 게임방을_지우면_시즌과_지난_시즌_순위도_지워진다() {
        String tag = UUID.randomUUID().toString().substring(0, 6);
        Member host = memberRepository.save(Member.builder().nickname("방장" + tag).build());
        Member other = memberRepository.save(Member.builder().nickname("멤버" + tag).build());
        Community community = communityRepository.save(new Community("테스트" + tag, "South Korea", null, host.getId()));
        communityMemberRepository.save(new CommunityMember(community, host));
        communityMemberRepository.save(new CommunityMember(community, other));
        BoardGame game = boardGameRepository.save(BoardGame.builder()
            .name("테스트게임" + tag).minPlayers(2).maxPlayers(4).ratingType(RatingType.ELO).build());

        Room room = roomFor(community, game, tag + "a", host, other);
        Room kept = roomFor(community, game, tag + "b", host, other);

        RoomSeason season = roomSeasonRepository.findAll().stream()
            .filter(s -> s.getRoomId().equals(room.getId())).findFirst().orElseThrow();
        snapshotRepository.save(SeasonRankSnapshot.from(season.getId(), 1,
            ratingRepository.findByRoomMember_Member_IdAndBoardGame_IdAndRoom_Id(host.getId(), game.getId(), room.getId()).orElseThrow()));
        assertThat(seasonsOf(room)).isNotEmpty();
        assertThat(snapshotsOf(room)).isNotEmpty();
        em.flush();
        em.clear(); // 실제 요청처럼 방을 DB에서 다시 읽게 (따로 저장한 자리가 room.roomMembers에 없다)

        roomService.deleteRoom(room.getId(), host.getId());

        assertThat(roomRepository.existsById(room.getId())).isFalse();
        assertThat(seasonsOf(room)).isEmpty();
        assertThat(snapshotsOf(room)).isEmpty();
        // 다른 게임방 시즌은 그대로
        assertThat(seasonsOf(kept)).hasSize(1);
    }

    /** 방장·멤버 둘이 한 판 둔 게임방. 첫 시즌은 방 만들 때처럼 연다 */
    private Room roomFor(Community community, BoardGame game, String code, Member host, Member other) {
        Room r = new Room("방" + code, code, game.getId());
        r.assignCommunity(community.getId());
        Room room = roomRepository.save(r);
        roomMemberRepository.save(new RoomMember(room, host, MemberRole.HOST));
        roomMemberRepository.save(new RoomMember(room, other, MemberRole.MEMBER));
        roomSeasonService.createFirstSeason(room.getId(), community.getId(), null, null);
        matchService.recordMatchResult(new MatchDto.ResultRequest(game.getId(), room.getId(), List.of(
            new MatchDto.ParticipantRequest(host.getId(), 1, null, null, null, null),
            new MatchDto.ParticipantRequest(other.getId(), 2, null, null, null, null))), host.getId());
        return room;
    }

    private List<RoomSeason> seasonsOf(Room room) {
        return roomSeasonRepository.findAll().stream().filter(s -> s.getRoomId().equals(room.getId())).toList();
    }

    private List<SeasonRankSnapshot> snapshotsOf(Room room) {
        return snapshotRepository.findAll().stream().filter(s -> s.getRoomId().equals(room.getId())).toList();
    }
}
