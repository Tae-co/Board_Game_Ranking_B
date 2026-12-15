package com.board_game_back.Service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.board_game_back.DTO.MatchDto;
import com.board_game_back.DTO.RoomDto;
import com.board_game_back.Entity.BoardGame;
import com.board_game_back.Entity.Community;
import com.board_game_back.Entity.CommunityMember;
import com.board_game_back.Entity.MatchParticipant;
import com.board_game_back.Entity.Member;
import com.board_game_back.Entity.MemberRole;
import com.board_game_back.Entity.PlayerGameRating;
import com.board_game_back.Entity.RatingType;
import com.board_game_back.Entity.Room;
import com.board_game_back.Entity.RoomMember;
import com.board_game_back.Entity.SeasonRankSnapshot;
import com.board_game_back.Exception.AppException;
import com.board_game_back.Exception.ErrorCode;
import com.board_game_back.Repository.BoardGameRepository;
import com.board_game_back.Repository.CommunityMemberRepository;
import com.board_game_back.Repository.CommunityRepository;
import com.board_game_back.Repository.MatchRecordRepository;
import com.board_game_back.Repository.MemberRepository;
import com.board_game_back.Repository.PlayerGameRatingRepository;
import com.board_game_back.Repository.RoomMemberRepository;
import com.board_game_back.Repository.RoomRepository;
import com.board_game_back.Repository.SeasonRankSnapshotRepository;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * 커뮤니티 나가기 — 실제 DB(로컬 Supabase)로 확인한다.
 * 나간 사람의 경기는 '나간 멤버'로 남고, 전체 재계산을 돌려도 남은 멤버 점수가 그대로여야 한다.
 * 테스트 트랜잭션은 끝나면 롤백된다.
 */
@SpringBootTest(properties = "jwt.secret=test-only-secret-not-for-production")
@Transactional
class CommunityLeaveAnonymizeIT {

    @Autowired CommunityService communityService;
    @Autowired MatchService matchService;
    @Autowired MemberRepository memberRepository;
    @Autowired CommunityRepository communityRepository;
    @Autowired CommunityMemberRepository communityMemberRepository;
    @Autowired RoomRepository roomRepository;
    @Autowired RoomMemberRepository roomMemberRepository;
    @Autowired BoardGameRepository boardGameRepository;
    @Autowired PlayerGameRatingRepository ratingRepository;
    @Autowired MatchRecordRepository matchRecordRepository;
    @Autowired SeasonRankSnapshotRepository snapshotRepository;

    @Autowired RoomService roomService;
    @Autowired SeasonService seasonService;

    private Member owner, a, leaver;
    private Community community;
    private BoardGame game;
    private Room room;
    private double ownerBefore, aBefore;

    /** 주인·가·나(나갈 사람) 셋이 한 방에서 3판. 나갈 사람이 1등을 많이 해 남은 사람 점수에 영향을 줬다 */
    private void seed() {
        String tag = UUID.randomUUID().toString().substring(0, 6);
        owner = memberRepository.save(Member.builder().nickname("주인" + tag).build());
        a = memberRepository.save(Member.builder().nickname("가" + tag).build());
        leaver = memberRepository.save(Member.builder().nickname("나" + tag).build());

        community = communityRepository.save(new Community("테스트" + tag, "South Korea", null, owner.getId()));
        for (Member m : List.of(owner, a, leaver)) communityMemberRepository.save(new CommunityMember(community, m));

        game = boardGameRepository.save(BoardGame.builder()
            .name("테스트게임" + tag).minPlayers(2).maxPlayers(4).ratingType(RatingType.ELO).build());
        Room r = new Room("방" + tag, tag, game.getId());
        r.assignCommunity(community.getId());
        room = roomRepository.save(r);
        roomMemberRepository.save(new RoomMember(room, owner, MemberRole.HOST));
        roomMemberRepository.save(new RoomMember(room, a, MemberRole.MEMBER));
        roomMemberRepository.save(new RoomMember(room, leaver, MemberRole.MEMBER));

        int[][] placements = { {3, 2, 1}, {2, 3, 1}, {1, 3, 2} };
        for (int[] p : placements) {
            matchService.recordMatchResult(new MatchDto.ResultRequest(game.getId(), room.getId(), List.of(
                new MatchDto.ParticipantRequest(owner.getId(), p[0], null, null, null, null),
                new MatchDto.ParticipantRequest(a.getId(), p[1], null, null, null, null),
                new MatchDto.ParticipantRequest(leaver.getId(), p[2], null, null, null, null))), owner.getId());
        }
        ownerBefore = score(owner, game, room);
        aBefore = score(a, game, room);
    }

    /** 나간 사람 줄이 익명 자리 하나('나간 멤버 #자리id')로 남았고, 재계산해도 남은 사람 점수가 그대로 */
    private RoomMember assertAnonymizedAndScoresKept() {
        List<RoomMember> seats = seats(room.getId(), game.getId());
        assertThat(seats).noneMatch(seat -> seat.getMember() != null && seat.getMember().getId().equals(leaver.getId()));
        List<RoomMember> left = seats.stream().filter(RoomMember::isLeft).toList();
        assertThat(left).hasSize(1);
        RoomMember leftSeat = left.get(0);
        assertThat(leftSeat.getMember()).isNull();
        assertThat(leftSeat.displayName()).isEqualTo("나간 멤버 #" + leftSeat.getId());
        assertThat(leftSeat.publicMemberId()).isEqualTo(-leftSeat.getId());

        assertThat(ratingOfSeat(leftSeat)).isEmpty();
        assertThat(roomService.getRoomMembers(room.getId()))
            .extracting(RoomDto.RoomMemberResponse::memberId).containsExactlyInAnyOrder(owner.getId(), a.getId());

        matchService.recalculateAllRatings();
        assertThat(score(owner, game, room)).isEqualTo(ownerBefore);
        assertThat(score(a, game, room)).isEqualTo(aBefore);
        assertThat(ratingOfSeat(leftSeat)).isEmpty();
        return leftSeat;
    }

    @Test
    void 커뮤니티를_나가면_경기는_나간_멤버로_남고_재계산해도_남은_멤버_점수는_그대로() {
        seed();
        communityService.leaveCommunity(community.getId(), leaver.getId());
        assertAnonymizedAndScoresKept();
    }

    @Test
    void 방을_나가면_경기는_나간_멤버로_남고_재계산해도_남은_멤버_점수는_그대로() {
        seed();
        roomService.leaveRoom(room.getId(), leaver.getId(), leaver.getId());
        assertAnonymizedAndScoresKept();
    }

    @Test
    void 경기_기록에는_나간_멤버_자리번호로_보인다() {
        seed();
        roomService.leaveRoom(room.getId(), leaver.getId(), leaver.getId());
        RoomMember leftSeat = assertAnonymizedAndScoresKept();

        List<MatchDto.MatchHistoryResponse> history = matchService.getMatchHistory(room.getId());
        assertThat(history).hasSize(3).allSatisfy(match -> {
            assertThat(match.participants()).extracting(MatchDto.ParticipantHistoryResponse::memberId)
                .containsExactlyInAnyOrder(owner.getId(), a.getId(), -leftSeat.getId());
            assertThat(match.participants()).extracting(MatchDto.ParticipantHistoryResponse::nickname)
                .contains("나간 멤버 #" + leftSeat.getId());
        });
    }

    @Test
    void 나간_멤버가_낀_경기도_자리_id로_수정된다() {
        seed();
        roomService.leaveRoom(room.getId(), leaver.getId(), leaver.getId());
        RoomMember leftSeat = assertAnonymizedAndScoresKept();

        // 화면처럼: 경기 기록에서 받은 참가자를 순위만 뒤집어 그대로 다시 보낸다
        MatchDto.MatchHistoryResponse match = matchService.getMatchHistory(room.getId()).get(0);
        List<MatchDto.ParticipantRequest> edited = match.participants().stream()
            .map(p -> new MatchDto.ParticipantRequest(p.memberId(), 4 - p.placement(), p.scoresJson(), null, null, p.roomMemberId()))
            .toList();
        matchService.updateMatchResult(match.matchId(), new MatchDto.ResultRequest(game.getId(), room.getId(), edited), owner.getId());

        MatchDto.MatchHistoryResponse after = matchService.getMatchHistory(room.getId()).stream()
            .filter(m -> m.matchId().equals(match.matchId())).findFirst().orElseThrow();
        assertThat(after.participants()).extracting(MatchDto.ParticipantHistoryResponse::roomMemberId)
            .contains(leftSeat.getId());
        for (MatchDto.ParticipantHistoryResponse p : match.participants()) {
            assertThat(after.participants()).filteredOn(q -> q.roomMemberId().equals(p.roomMemberId()))
                .singleElement().extracting(MatchDto.ParticipantHistoryResponse::placement).isEqualTo(4 - p.placement());
        }
    }

    @Test
    void 나간_멤버를_원래_없던_경기에_새로_넣을_수는_없다() {
        seed();
        matchService.recordMatchResult(new MatchDto.ResultRequest(game.getId(), room.getId(), List.of(
            new MatchDto.ParticipantRequest(owner.getId(), 1, null, null, null, null),
            new MatchDto.ParticipantRequest(a.getId(), 2, null, null, null, null))), owner.getId());
        Long twoPlayerMatchId = matchService.getMatchHistory(room.getId()).stream()
            .filter(m -> m.participants().size() == 2).findFirst().orElseThrow().matchId();
        ownerBefore = score(owner, game, room);
        aBefore = score(a, game, room);
        roomService.leaveRoom(room.getId(), leaver.getId(), leaver.getId());
        RoomMember leftSeat = assertAnonymizedAndScoresKept();

        assertThatThrownBy(() -> matchService.updateMatchResult(twoPlayerMatchId, new MatchDto.ResultRequest(game.getId(), room.getId(), List.of(
                new MatchDto.ParticipantRequest(owner.getId(), 1, null, null, null, null),
                new MatchDto.ParticipantRequest(a.getId(), 2, null, null, null, null),
                new MatchDto.ParticipantRequest(null, 3, null, null, null, leftSeat.getId()))), owner.getId()))
            .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.PARTICIPANT_NOT_ROOM_MEMBER));
    }

    @Test
    void 나간_멤버는_명예의_전당_상을_받지_않는다() {
        seed();  // 나갈 사람이 3판 중 2판 1등 → 나가기 전에는 최다 승리
        assertThat(seasonService.getStatus(community.getId()).awards())
            .anyMatch(aw -> aw.type().equals("MOST_WINS") && aw.memberId().equals(leaver.getId()));

        communityService.leaveCommunity(community.getId(), leaver.getId());

        assertThat(seasonService.getStatus(community.getId()).awards())
            .allMatch(aw -> aw.memberId() > 0)
            .noneMatch(aw -> aw.memberId().equals(leaver.getId()));
    }

    @Test
    void 회원_탈퇴하면_회원은_지워지고_경기는_나간_멤버로_남아_점수는_그대로() {
        seed();
        roomService.deleteMember(leaver.getId());

        assertThat(memberRepository.findById(leaver.getId())).isEmpty();
        assertAnonymizedAndScoresKept();
    }

    @Test
    void 기록이_없는_자리는_나가면_지운다() {
        seed();
        Member newcomer = memberRepository.save(Member.builder().nickname("새" + room.getInviteCode()).build());
        communityMemberRepository.save(new CommunityMember(community, newcomer));
        roomService.joinRoom(room.getInviteCode(), newcomer.getId());
        long seatsBefore = roomMemberRepository.count();

        roomService.leaveRoom(room.getId(), newcomer.getId(), newcomer.getId());

        assertThat(roomMemberRepository.count()).isEqualTo(seatsBefore - 1);
        assertThat(seats(room.getId(), game.getId())).noneMatch(RoomMember::isLeft);
    }

    @Test
    void 지난_시즌_순위만_있어도_자리는_익명으로_남는다() {
        seed();
        RoomMember leaverSeat = roomMemberRepository.findByRoomIdAndMemberId(room.getId(), leaver.getId()).orElseThrow();
        // 경기 기록을 지운 방(예: 경기 삭제)이라도 지난 시즌 순위표에는 남아 있을 수 있다
        Long seatId = leaverSeat.getId();
        snapshotRepository.save(SeasonRankSnapshot.from(-1L, 1,
            ratingRepository.findByRoomMember_Member_IdAndBoardGame_IdAndRoom_Id(leaver.getId(), game.getId(), room.getId()).orElseThrow()));
        matchRecordRepository.deleteByRoomId(room.getId());

        roomService.leaveRoom(room.getId(), leaver.getId(), leaver.getId());

        RoomMember after = roomMemberRepository.findById(seatId).orElseThrow();
        assertThat(after.isLeft()).isTrue();
        assertThat(after.getMember()).isNull();
    }

    @Test
    void 방을_나갔다_다시_들어오면_새_자리로_새로_시작() {
        seed();
        roomService.leaveRoom(room.getId(), leaver.getId(), leaver.getId());
        roomService.joinRoom(room.getInviteCode(), leaver.getId());

        matchService.recalculateAllRatings();

        RoomMember newSeat = roomMemberRepository.findByRoomIdAndMemberId(room.getId(), leaver.getId()).orElseThrow();
        assertThat(newSeat.isLeft()).isFalse();
        assertThat(seats(room.getId(), game.getId())).doesNotContain(newSeat);
        assertThat(ratingRepository.findByRoomMember_Member_IdAndBoardGame_IdAndRoom_Id(leaver.getId(), game.getId(), room.getId()))
            .get().extracting(PlayerGameRating::getPlayCount).isEqualTo(0);
        assertThat(score(owner, game, room)).isEqualTo(ownerBefore);
        assertThat(score(a, game, room)).isEqualTo(aBefore);
    }

    private double score(Member m, BoardGame game, Room room) {
        return ratingRepository.findByRoomMember_Member_IdAndBoardGame_IdAndRoom_Id(m.getId(), game.getId(), room.getId())
            .orElseThrow().getGameStats().getDisplayScore();
    }

    private java.util.Optional<PlayerGameRating> ratingOfSeat(RoomMember seat) {
        return ratingRepository.findByRoomIdAndBoardGameIdOrderByGameStatsRatingDesc(room.getId(), game.getId()).stream()
            .filter(r -> r.getRoomMember().getId().equals(seat.getId())).findFirst();
    }

    /** 이 방·게임 경기에 나온 자리들 */
    private List<RoomMember> seats(Long roomId, Long boardGameId) {
        return matchRecordRepository.findByRoomIdAndBoardGameIdWithParticipantsAsc(roomId, boardGameId)
            .stream().flatMap(mr -> mr.getParticipants().stream()).map(MatchParticipant::getRoomMember)
            .distinct().collect(Collectors.toList());
    }
}
