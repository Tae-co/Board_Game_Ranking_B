package com.board_game_back.Service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.board_game_back.DTO.CommunityDto;
import com.board_game_back.DTO.GuestDto;
import com.board_game_back.DTO.MatchDto;
import com.board_game_back.DTO.RankingDto.GameRankingResponse;
import com.board_game_back.Entity.BoardGame;
import com.board_game_back.Entity.Community;
import com.board_game_back.Entity.CommunityAdmin;
import com.board_game_back.Entity.CommunityMember;
import com.board_game_back.Entity.Member;
import com.board_game_back.Entity.MemberRole;
import com.board_game_back.Entity.RatingType;
import com.board_game_back.Entity.Room;
import com.board_game_back.Entity.RoomMember;
import com.board_game_back.Exception.AppException;
import com.board_game_back.Exception.ErrorCode;
import com.board_game_back.Repository.BoardGameRepository;
import com.board_game_back.Repository.CommunityAdminRepository;
import com.board_game_back.Repository.CommunityMemberRepository;
import com.board_game_back.Repository.CommunityRepository;
import com.board_game_back.Repository.GuestClaimRepository;
import com.board_game_back.Repository.MemberRepository;
import com.board_game_back.Repository.RoomMemberRepository;
import com.board_game_back.Repository.RoomRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * 게스트 = 회원 없는 게임방 자리 (V28) — 실제 DB(로컬 Supabase)로 확인한다. 테스트 트랜잭션은 끝나면 롤백된다.
 * 게스트도 회원처럼 점수가 쌓이고, 이어받으면 점수·판수를 그대로 넘긴다 (decision-log 41·42).
 */
@SpringBootTest(properties = "jwt.secret=test-only-secret-not-for-production")
@Transactional
class GuestSeatIT {

    @Autowired GuestService guestService;
    @Autowired MatchService matchService;
    @Autowired RankingService rankingService;
    @Autowired RoomService roomService;
    @Autowired CommunityService communityService;
    @Autowired SeasonService seasonService;
    @Autowired MemberRepository memberRepository;
    @Autowired CommunityRepository communityRepository;
    @Autowired CommunityMemberRepository communityMemberRepository;
    @Autowired CommunityAdminRepository communityAdminRepository;
    @Autowired BoardGameRepository boardGameRepository;
    @Autowired RoomRepository roomRepository;
    @Autowired RoomMemberRepository roomMemberRepository;
    @Autowired GuestClaimRepository guestClaimRepository;
    @Autowired EntityManager em;

    /** DB에 저장했다 읽으면 소수 끝자리가 달라질 수 있다 */
    private static final org.assertj.core.data.Offset<Double> EPS = org.assertj.core.data.Offset.offset(1e-6);

    private String tag;
    private Member host, friend;
    private Community community;
    private BoardGame game;
    private Room room;

    /** 방장(커뮤니티 어드민)과 회원 친구가 있는 게임방 */
    private void seed(RatingType type) {
        tag = UUID.randomUUID().toString().substring(0, 6);
        host = member("방장");
        friend = member("친구");
        community = communityRepository.save(new Community("테스트" + tag, "South Korea", null, host.getId()));
        communityAdminRepository.save(new CommunityAdmin(community, host));
        for (Member m : List.of(host, friend)) communityMemberRepository.save(new CommunityMember(community, m));
        game = boardGameRepository.save(BoardGame.builder()
            .name("테스트게임" + tag).minPlayers(2).maxPlayers(4).ratingType(type).build());
        Room r = new Room("방" + tag, tag, game.getId());
        r.assignCommunity(community.getId());
        room = roomRepository.save(r);
        roomMemberRepository.save(new RoomMember(room, host, MemberRole.HOST));
        roomMemberRepository.save(new RoomMember(room, friend, MemberRole.MEMBER));
    }

    private Member member(String name) {
        return memberRepository.save(Member.builder().nickname(name + (tag != null ? tag : "") + UUID.randomUUID().toString().substring(0, 4)).build());
    }

    /** 커뮤니티에 들어와 게임방에 참가만 한 새 회원 */
    private Member newcomer() {
        Member m = member("새");
        communityMemberRepository.save(new CommunityMember(community, m));
        roomService.joinRoom(room.getInviteCode(), m.getId());
        return m;
    }

    private static MatchDto.ParticipantRequest byMember(Member m, int placement) {
        return new MatchDto.ParticipantRequest(m.getId(), placement, null, null, null, null);
    }

    private static MatchDto.ParticipantRequest byGuest(GuestDto.Response g, int placement) {
        return new MatchDto.ParticipantRequest(g.memberId(), placement, null, null, null, g.roomMemberId());
    }

    private List<MatchDto.ResultResponse> record(MatchDto.ParticipantRequest... participants) {
        return matchService.recordMatchResult(
            new MatchDto.ResultRequest(game.getId(), room.getId(), List.of(participants)), host.getId());
    }

    private Map<String, GameRankingResponse> ranking() {
        return rankingService.getRoomRanking(room.getId(), game.getId()).stream()
            .collect(Collectors.toMap(GameRankingResponse::nickname, Function.identity()));
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(AppException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void 게스트를_추가하면_목록에_나오고_같은_이름은_막힌다() {
        seed(RatingType.ELO);
        GuestDto.Response g = guestService.addGuest(room.getId(), " 민수 ", host.getId());

        assertThat(g.name()).isEqualTo("민수");
        assertThat(g.memberId()).isEqualTo(-g.roomMemberId());
        assertThat(guestService.getGuests(room.getId())).extracting(GuestDto.Response::name).containsExactly("민수");
        assertError(() -> guestService.addGuest(room.getId(), "민수", friend.getId()), ErrorCode.GUEST_NAME_TAKEN);
        // 게임방 인원 수·멤버 목록에는 안 들어간다
        assertThat(roomService.getRoomMembers(room.getId())).hasSize(2);
        assertThat(communityService.getCommunityRooms(community.getId(), host.getId()))
            .singleElement().extracting(CommunityDto.RoomResponse::memberCount).isEqualTo(2L);
    }

    @Test
    void 칩_게임방에는_게스트를_넣을_수_없다() {
        seed(RatingType.CHIP);
        assertError(() -> guestService.addGuest(room.getId(), "민수", host.getId()), ErrorCode.GUEST_NOT_IN_CHIP_GAME);
    }

    @Test
    void 게스트도_회원처럼_점수가_바뀌고_랭킹에_게스트로_나온다() {
        seed(RatingType.ELO);
        GuestDto.Response g = guestService.addGuest(room.getId(), "민수", host.getId());

        // 게스트가 이기면 게스트 점수가 오른다 (진 방장은 하한 500이라 그대로)
        List<MatchDto.ResultResponse> result = record(byGuest(g, 1), byMember(host, 2));
        assertThat(result).filteredOn(MatchDto.ResultResponse::guest).singleElement()
            .satisfies(r -> assertThat(r.ratingChange()).isPositive());
        // 게스트에게 진 회원도 하한 위라면 점수가 내려간다
        record(byMember(host, 1), byMember(friend, 2));
        List<MatchDto.ResultResponse> second = record(byGuest(g, 1), byMember(host, 2));
        assertThat(second).filteredOn(r -> !r.guest()).singleElement()
            .satisfies(r -> assertThat(r.ratingChange()).isNegative());
        GameRankingResponse guestRow = ranking().get("민수");
        assertThat(guestRow.guest()).isTrue();
        assertThat(guestRow.playCount()).isEqualTo(2);
        assertThat(guestRow.roomMemberId()).isEqualTo(g.roomMemberId());
        assertThat(ranking().get(host.getNickname()).guest()).isFalse();
        assertThat(matchService.getMatchHistory(room.getId()).get(0).participants())
            .filteredOn(MatchDto.ParticipantHistoryResponse::guest).extracting(MatchDto.ParticipantHistoryResponse::nickname)
            .containsExactly("민수");
        assertThat(guestService.getGuests(room.getId())).singleElement().satisfies(x -> {
            assertThat(x.matchCount()).isEqualTo(2);
            assertThat(x.score()).isEqualTo(guestRow.rating());
        });
    }

    @Test
    void 게스트끼리만_한_판도_기록되고_기록한_멤버_점수는_그대로() {
        seed(RatingType.ELO);
        GuestDto.Response a = guestService.addGuest(room.getId(), "민수", host.getId());
        GuestDto.Response b = guestService.addGuest(room.getId(), "영희", host.getId());
        List<MatchDto.ResultResponse> results = record(byGuest(a, 1), byGuest(b, 2));

        assertThat(results).allMatch(MatchDto.ResultResponse::guest);
        // 둘 다 시작 500이라 진 쪽은 하한에 걸려 0, 이긴 쪽만 오른다
        assertThat(results).extracting(MatchDto.ResultResponse::ratingChange).containsExactly(187.5, 0.0);
        Map<String, GameRankingResponse> rows = ranking();
        assertThat(rows.get("민수").rating()).isGreaterThan(rows.get("영희").rating());
        assertThat(rows.get("민수").playCount()).isEqualTo(1);
        assertThat(rows).doesNotContainKey(host.getNickname());
    }

    @Test
    void 게스트가_낀_경기도_재계산하면_같은_점수() {
        seed(RatingType.ELO);
        GuestDto.Response g = guestService.addGuest(room.getId(), "민수", host.getId());
        record(byMember(host, 1), byGuest(g, 2), byMember(friend, 3));
        record(byGuest(g, 1), byMember(friend, 2));
        Map<String, GameRankingResponse> before = ranking();

        matchService.recalculateAllRatings();

        Map<String, GameRankingResponse> after = ranking();
        for (String name : before.keySet()) {
            assertThat(after.get(name).rating()).as(name).isCloseTo(before.get(name).rating(), EPS);
            assertThat(after.get(name).playCount()).as(name).isEqualTo(before.get(name).playCount());
        }
    }

    @Test
    void 이어받으면_게스트_점수와_판을_그대로_가져가고_다른_사람_점수는_그대로() {
        seed(RatingType.ELO);
        GuestDto.Response g = guestService.addGuest(room.getId(), "민수", host.getId());
        record(byMember(host, 1), byGuest(g, 2), byMember(friend, 3));
        record(byGuest(g, 1), byMember(host, 2));
        Map<String, GameRankingResponse> before = ranking();
        GameRankingResponse guestBefore = before.get("민수");

        Member minsu = newcomer();
        assertThat(guestService.getClaims(room.getId(), minsu.getId()).playedHere()).isFalse();
        GuestDto.ClaimResponse claim = guestService.requestClaim(room.getId(), g.guestId(), minsu.getId());
        assertThat(guestService.getGuests(room.getId())).singleElement().extracting(GuestDto.Response::claimPending).isEqualTo(true);
        assertThat(guestService.getClaims(room.getId(), host.getId()).pending()).hasSize(1);
        assertThat(communityService.getCommunityRooms(community.getId(), host.getId()))
            .singleElement().extracting(CommunityDto.RoomResponse::pendingGuestClaims).isEqualTo(1L);
        // 어드민이 아니면 승인 못 한다
        assertError(() -> guestService.approveClaim(room.getId(), claim.claimId(), friend.getId()), ErrorCode.GUEST_CLAIM_ADMIN_ONLY);

        guestService.approveClaim(room.getId(), claim.claimId(), host.getId());
        em.flush();
        em.clear();

        Map<String, GameRankingResponse> after = ranking();
        assertThat(after).doesNotContainKey("민수");
        GameRankingResponse mine = after.get(minsu.getNickname());
        assertThat(mine.guest()).isFalse();
        assertThat(mine.rating()).isCloseTo(guestBefore.rating(), EPS);
        assertThat(mine.playCount()).isEqualTo(guestBefore.playCount());
        assertThat(mine.roomMemberId()).isEqualTo(g.roomMemberId());
        assertThat(after.get(host.getNickname()).rating()).isCloseTo(before.get(host.getNickname()).rating(), EPS);
        assertThat(after.get(friend.getNickname()).rating()).isCloseTo(before.get(friend.getNickname()).rating(), EPS);
        // 자리는 하나만, 원래 게스트 이름은 남는다
        RoomMember seat = roomMemberRepository.findByRoomIdAndMemberId(room.getId(), minsu.getId()).orElseThrow();
        assertThat(seat.getId()).isEqualTo(g.roomMemberId());
        assertThat(seat.getGuestName()).isEqualTo("민수");
        assertThat(guestService.getGuests(room.getId())).isEmpty();
        assertThat(guestService.getClaims(room.getId(), minsu.getId()).playedHere()).isTrue();
        // 전체 랭킹 최고점에도 바로 들어간다
        assertThat(memberRepository.findById(minsu.getId()).orElseThrow().getBestDisplayScore())
            .isCloseTo(guestBefore.rating(), EPS);
        assertThat(matchService.getMatchHistory(room.getId()))
            .allSatisfy(m -> assertThat(m.participants()).noneMatch(MatchDto.ParticipantHistoryResponse::guest));

        // 재계산해도 그대로
        matchService.recalculateAllRatings();
        assertThat(ranking().get(minsu.getNickname()).rating()).isCloseTo(guestBefore.rating(), EPS);
    }

    @Test
    void 이_게임방에서_한_판이라도_한_멤버는_이어받을_수_없다() {
        seed(RatingType.ELO);
        GuestDto.Response g = guestService.addGuest(room.getId(), "민수", host.getId());
        record(byMember(host, 1), byGuest(g, 2));

        // 이미 한 판 한 방장은 요청부터 막힌다
        assertError(() -> guestService.requestClaim(room.getId(), g.guestId(), host.getId()),
            ErrorCode.GUEST_CLAIM_ALREADY_PLAYED);

        // 요청 뒤 승인 전에 한 판을 하면 승인이 막힌다
        Member late = newcomer();
        GuestDto.ClaimResponse claim = guestService.requestClaim(room.getId(), g.guestId(), late.getId());
        record(byMember(host, 1), byMember(late, 2));
        assertError(() -> guestService.approveClaim(room.getId(), claim.claimId(), host.getId()),
            ErrorCode.GUEST_CLAIM_ALREADY_PLAYED);

        // 대기 요청은 게스트당 1건
        Member other = newcomer();
        assertError(() -> guestService.requestClaim(room.getId(), g.guestId(), other.getId()), ErrorCode.GUEST_CLAIM_PENDING);
        guestService.rejectClaim(room.getId(), claim.claimId(), host.getId());
        assertThat(guestService.getClaims(room.getId(), late.getId()).mine().status()).isEqualTo("REJECTED");
        guestService.requestClaim(room.getId(), g.guestId(), other.getId());
    }

    @Test
    void 방장이_이어받아도_방장으로_남는다() {
        seed(RatingType.ELO);
        GuestDto.Response g = guestService.addGuest(room.getId(), "민수", friend.getId());
        Member newHost = newcomer();
        // 혼자 남은 방장 대신 새 회원에게 방장을 넘겼다고 치고, 그 사람이 기록을 이어받는다
        roomMemberRepository.findByRoomIdAndMemberId(room.getId(), newHost.getId()).orElseThrow().promoteToHost();
        record(byMember(friend, 1), byGuest(g, 2));

        GuestDto.ClaimResponse claim = guestService.requestClaim(room.getId(), g.guestId(), newHost.getId());
        guestService.approveClaim(room.getId(), claim.claimId(), host.getId());

        assertThat(roomMemberRepository.findByRoomIdAndMemberId(room.getId(), newHost.getId()).orElseThrow().getRole())
            .isEqualTo(MemberRole.HOST);
    }

    @Test
    void 커뮤니티_결산_상에도_게스트가_나온다() {
        seed(RatingType.ELO);
        GuestDto.Response g = guestService.addGuest(room.getId(), "민수", host.getId());
        record(byGuest(g, 1), byMember(host, 2));
        record(byGuest(g, 1), byMember(friend, 2));

        assertThat(seasonService.getStatus(community.getId()).awards())
            .anyMatch(a -> a.type().equals("MOST_WINS") && a.memberId().equals(g.memberId()) && a.nickname().equals("민수"));
    }

    @Test
    void 게임방을_지우면_게스트와_요청도_지워진다() {
        seed(RatingType.ELO);
        GuestDto.Response g = guestService.addGuest(room.getId(), "민수", host.getId());
        record(byMember(host, 1), byGuest(g, 2));
        Member m = newcomer();
        GuestDto.ClaimResponse claim = guestService.requestClaim(room.getId(), g.guestId(), m.getId());
        em.flush();
        em.clear();

        roomService.deleteRoom(room.getId(), host.getId());
        em.flush();

        assertThat(roomMemberRepository.findById(g.roomMemberId())).isEmpty();
        assertThat(guestClaimRepository.findById(claim.claimId())).isEmpty();
    }

    @Test
    void 게스트_이름이_게임방_멤버_닉네임과_같으면_막힌다() {
        seed(RatingType.ELO);
        assertError(() -> guestService.addGuest(room.getId(), friend.getNickname().toUpperCase(), host.getId()),
            ErrorCode.GUEST_NAME_IS_MEMBER);
        // 게임방을 나간 사람의 닉네임은 쓸 수 있다
        roomService.leaveRoom(room.getId(), friend.getId(), friend.getId());
        assertThat(guestService.addGuest(room.getId(), friend.getNickname(), host.getId()).name()).isEqualTo(friend.getNickname());
    }

    @Test
    void 한_요청을_승인하면_같은_사람의_다른_대기_요청은_지워지고_그_게스트는_다른_사람이_요청할_수_있다() {
        seed(RatingType.ELO);
        GuestDto.Response g1 = guestService.addGuest(room.getId(), "민수", host.getId());
        GuestDto.Response g2 = guestService.addGuest(room.getId(), "영희", host.getId());
        Member late = newcomer();
        GuestDto.ClaimResponse c1 = guestService.requestClaim(room.getId(), g1.guestId(), late.getId());
        GuestDto.ClaimResponse c2 = guestService.requestClaim(room.getId(), g2.guestId(), late.getId());

        guestService.approveClaim(room.getId(), c1.claimId(), host.getId());
        em.flush();
        em.clear(); // 일괄 삭제는 영속성 캐시를 거치지 않는다

        assertThat(guestClaimRepository.findById(c1.claimId())).isPresent();
        assertThat(guestClaimRepository.findById(c2.claimId())).isEmpty();
        assertThat(guestService.getClaims(room.getId(), host.getId()).pending()).isEmpty();
        Member other = newcomer();
        guestService.requestClaim(room.getId(), g2.guestId(), other.getId());
    }

    @Test
    void 게임방을_나갔다_다시_들어오면_예전_요청과_거절_안내가_안_보인다() {
        seed(RatingType.ELO);
        GuestDto.Response g1 = guestService.addGuest(room.getId(), "민수", host.getId());
        GuestDto.Response g2 = guestService.addGuest(room.getId(), "영희", host.getId());
        Member late = newcomer();
        GuestDto.ClaimResponse rejected = guestService.requestClaim(room.getId(), g1.guestId(), late.getId());
        guestService.rejectClaim(room.getId(), rejected.claimId(), host.getId());
        assertThat(guestService.getClaims(room.getId(), late.getId()).mine().status()).isEqualTo("REJECTED");

        // 강퇴됐다 다시 들어옴
        roomService.leaveRoom(room.getId(), late.getId(), host.getId());
        roomService.joinRoom(room.getInviteCode(), late.getId());
        assertThat(guestService.getClaims(room.getId(), late.getId()).mine()).isNull();

        // 나가기 전에 걸어 둔 대기 요청도 지워져 다른 사람이 그 게스트를 요청할 수 있다
        GuestDto.ClaimResponse pending = guestService.requestClaim(room.getId(), g2.guestId(), late.getId());
        roomService.leaveRoom(room.getId(), late.getId(), late.getId());
        em.flush();
        em.clear();
        assertThat(guestClaimRepository.findById(pending.claimId())).isEmpty();
        guestService.requestClaim(room.getId(), g2.guestId(), newcomer().getId());
    }
}
