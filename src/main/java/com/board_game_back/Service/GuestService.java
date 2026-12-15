package com.board_game_back.Service;

import com.board_game_back.DTO.GuestDto;
import com.board_game_back.Entity.BoardGame;
import com.board_game_back.Entity.GuestClaim;
import com.board_game_back.Entity.Member;
import com.board_game_back.Entity.MemberRole;
import com.board_game_back.Entity.PlayerGameRating;
import com.board_game_back.Entity.Room;
import com.board_game_back.Entity.RoomMember;
import com.board_game_back.Exception.AppException;
import com.board_game_back.Exception.ErrorCode;
import com.board_game_back.Repository.BoardGameRepository;
import com.board_game_back.Repository.CommunityAdminRepository;
import com.board_game_back.Repository.GuestClaimRepository;
import com.board_game_back.Repository.MatchParticipantRepository;
import com.board_game_back.Repository.MemberRepository;
import com.board_game_back.Repository.PlayerGameRatingRepository;
import com.board_game_back.Repository.RoomMemberRepository;
import com.board_game_back.Repository.RoomRepository;
import com.board_game_back.Repository.SeasonRankSnapshotRepository;
import com.board_game_back.Utils.NicknameRules;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 게스트 플레이어와 이어받기. 기획: docs/plans/guest-player.md, docs/plans/room-seat.md 「2단계」
 *
 * <ul>
 *   <li>게스트는 회원 없이 이름만 있는 게임방 자리다. 회원처럼 점수가 쌓이고 게임방 랭킹에 나온다 (전체 랭킹·티어는 회원만).</li>
 *   <li>이어받기: 이 게임방에서 한 판도 안 한 멤버가 게스트를 골라 요청 → 커뮤니티 어드민이 승인하면 게스트 자리가
 *       그 회원의 자리가 된다. 경기·점수·시즌 순위 줄은 자리를 가리키므로 그대로 넘어가고, 다른 사람 점수는 안 바뀐다.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class GuestService {

    private final RoomRepository roomRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final GuestClaimRepository guestClaimRepository;
    private final MemberRepository memberRepository;
    private final MatchParticipantRepository matchParticipantRepository;
    private final PlayerGameRatingRepository ratingRepository;
    private final SeasonRankSnapshotRepository snapshotRepository;
    private final CommunityAdminRepository communityAdminRepository;
    private final BoardGameRepository boardGameRepository;
    private final MatchService matchService;

    @Transactional(readOnly = true)
    public List<GuestDto.Response> getGuests(Long roomId) {
        Room room = roomOf(roomId);
        List<RoomMember> guests = roomMemberRepository.findGuestsByRoomId(roomId);
        List<Long> seatIds = guests.stream().map(RoomMember::getId).toList();
        Stats stats = statsOf(room, seatIds);
        Set<Long> pending = seatIds.isEmpty() ? Set.of() : new HashSet<>(guestClaimRepository.findPendingSeatIds(seatIds));
        return guests.stream().map(g -> toResponse(g, stats, pending.contains(g.getId()))).toList();
    }

    @Transactional
    public GuestDto.Response addGuest(Long roomId, String rawName, Long requesterId) {
        Room room = roomOf(roomId);
        requireRoomMember(roomId, requesterId);
        if (isChipRoom(room)) throw new AppException(ErrorCode.GUEST_NOT_IN_CHIP_GAME);

        String name = rawName == null ? null : rawName.trim();
        if (!NicknameRules.isValid(name)) throw new AppException(ErrorCode.GUEST_NAME_INVALID);
        if (roomMemberRepository.existsGuestName(roomId, name)) throw new AppException(ErrorCode.GUEST_NAME_TAKEN);
        // 랭킹에 같은 이름이 둘 나오면 누가 회원인지 헷갈린다
        if (roomMemberRepository.existsMemberNickname(roomId, name)) throw new AppException(ErrorCode.GUEST_NAME_IS_MEMBER);

        RoomMember guest = roomMemberRepository.save(RoomMember.guest(room, name, requesterId));
        return toResponse(guest, Stats.EMPTY, false);
    }

    @Transactional(readOnly = true)
    public GuestDto.ClaimsResponse getClaims(Long roomId, Long requesterId) {
        Room room = roomOf(roomId);
        boolean canDecide = canDecide(room, requesterId);

        List<GuestClaim> pending = canDecide ? guestClaimRepository.findPendingByRoomId(roomId) : List.of();
        Optional<GuestClaim> mine = guestClaimRepository.findByRoomIdAndRequester(roomId, requesterId).stream().findFirst();

        List<GuestClaim> all = new ArrayList<>(pending);
        mine.ifPresent(all::add);
        Stats stats = statsOf(room, all.stream().map(c -> c.getGuestSeat().getId()).distinct().toList());
        Map<Long, String> nicknames = nicknamesOf(all.stream().map(GuestClaim::getRequesterMemberId).distinct().toList());

        boolean playedHere = roomMemberRepository.findByRoomIdAndMemberId(roomId, requesterId)
            .map(this::hasRecords).orElse(false);
        return new GuestDto.ClaimsResponse(
            canDecide,
            playedHere,
            pending.stream().map(c -> toClaimResponse(c, stats, nicknames)).toList(),
            mine.map(c -> toClaimResponse(c, stats, nicknames)).orElse(null));
    }

    @Transactional
    public GuestDto.ClaimResponse requestClaim(Long roomId, Long guestId, Long requesterId) {
        Room room = roomOf(roomId);
        RoomMember requesterSeat = requireRoomMember(roomId, requesterId);
        RoomMember guest = guestOf(roomId, guestId);
        // 이미 이 게임방에서 기록이 있는 사람이 가져가면 한 사람 기록이 두 자리로 나뉜다 (decision-log 41)
        if (hasRecords(requesterSeat)) throw new AppException(ErrorCode.GUEST_CLAIM_ALREADY_PLAYED);
        if (!guestClaimRepository.findPendingSeatIds(List.of(guest.getId())).isEmpty()) {
            throw new AppException(ErrorCode.GUEST_CLAIM_PENDING);
        }
        GuestClaim claim = guestClaimRepository.save(new GuestClaim(guest, requesterId));
        return toClaimResponse(claim, statsOf(room, List.of(guest.getId())), nicknamesOf(List.of(requesterId)));
    }

    /** 승인: 요청자의 빈 자리를 지우고 게스트 자리를 요청자 자리로 만든다. 되돌릴 수 없다. */
    @Transactional
    public void approveClaim(Long roomId, Long claimId, Long deciderId) {
        GuestClaim claim = pendingClaimOf(roomId, claimId, deciderId);
        RoomMember guest = claim.getGuestSeat();
        if (!guest.isGuest()) throw new AppException(ErrorCode.GUEST_NOT_FOUND);

        // 요청 뒤에 게임방을 나갔거나 한 판을 했을 수 있다 — 승인 시점에 다시 본다
        RoomMember claimerSeat = roomMemberRepository.findByRoomIdAndMemberId(roomId, claim.getRequesterMemberId())
            .orElseThrow(() -> new AppException(ErrorCode.TARGET_NOT_ROOM_MEMBER));
        if (hasRecords(claimerSeat)) throw new AppException(ErrorCode.GUEST_CLAIM_ALREADY_PLAYED);
        Member claimer = claimerSeat.getMember();
        MemberRole role = claimerSeat.getRole(); // 방장이 이어받아도 방장으로 남는다

        // (room_id, member_id)가 UNIQUE라 빈 자리를 먼저 지운다. 판이 없어도 점수 줄(500점, 0판)은 있을 수 있다
        ratingRepository.deleteByRoomMember_Id(claimerSeat.getId());
        roomMemberRepository.delete(claimerSeat);
        roomMemberRepository.flush();

        guest.claimBy(claimer, role);
        claim.decide(true, deciderId);
        roomMemberRepository.save(guest);
        guestClaimRepository.save(claim);
        // 같은 사람이 다른 게스트에도 요청했으면 이제 승인할 수 없다(이미 기록이 생김) — 남겨 두면 그 게스트를 다른 사람이 요청 못 한다
        guestClaimRepository.deletePendingByRoomIdAndRequester(roomId, claimer.getId());
        // 넘겨받은 게임방 점수가 회원의 최고점이면 전체 랭킹·티어에도 바로 반영한다
        matchService.refreshOverall(claimer);
    }

    @Transactional
    public void rejectClaim(Long roomId, Long claimId, Long deciderId) {
        GuestClaim claim = pendingClaimOf(roomId, claimId, deciderId);
        claim.decide(false, deciderId);
        guestClaimRepository.save(claim);
    }

    /** 커뮤니티 로비 게임방 카드의 "요청 N". 어드민이 아니면 빈 맵 */
    @Transactional(readOnly = true)
    public Map<Long, Long> pendingCountsForAdmin(Long communityId, Collection<Long> roomIds, Long requesterId) {
        if (roomIds.isEmpty() || requesterId == null
            || !communityAdminRepository.existsByCommunityIdAndMemberId(communityId, requesterId)) {
            return Map.of();
        }
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : guestClaimRepository.countPendingByRoomIds(roomIds)) {
            counts.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        return counts;
    }

    // ── 내부 ──

    private Room roomOf(Long roomId) {
        return roomRepository.findById(roomId).orElseThrow(() -> new AppException(ErrorCode.ROOM_NOT_FOUND));
    }

    private GuestClaim pendingClaimOf(Long roomId, Long claimId, Long deciderId) {
        if (!canDecide(roomOf(roomId), deciderId)) throw new AppException(ErrorCode.GUEST_CLAIM_ADMIN_ONLY);
        GuestClaim claim = guestClaimRepository.findById(claimId)
            .filter(c -> c.getGuestSeat().getRoom().getId().equals(roomId))
            .orElseThrow(() -> new AppException(ErrorCode.GUEST_CLAIM_NOT_FOUND));
        if (!claim.isPending()) throw new AppException(ErrorCode.GUEST_CLAIM_ALREADY_DECIDED);
        return claim;
    }

    /** 승인하는 사람 = 커뮤니티 어드민. 커뮤니티가 없는 옛 게임방은 방장 */
    private boolean canDecide(Room room, Long memberId) {
        if (room.getCommunityId() != null) {
            return communityAdminRepository.existsByCommunityIdAndMemberId(room.getCommunityId(), memberId);
        }
        return roomMemberRepository.findByRoomIdAndMemberId(room.getId(), memberId)
            .map(rm -> rm.getRole() == MemberRole.HOST).orElse(false);
    }

    private RoomMember requireRoomMember(Long roomId, Long memberId) {
        return roomMemberRepository.findByRoomIdAndMemberId(roomId, memberId)
            .orElseThrow(() -> new AppException(ErrorCode.NOT_ROOM_MEMBER));
    }

    private RoomMember guestOf(Long roomId, Long guestId) {
        return roomMemberRepository.findById(guestId)
            .filter(g -> g.getRoom().getId().equals(roomId) && g.isGuest())
            .orElseThrow(() -> new AppException(ErrorCode.GUEST_NOT_FOUND));
    }

    /** 이 자리에 경기나 지난 시즌 순위가 있는지 (경기를 지운 게임방은 시즌 순위만 남아 있을 수 있다) */
    private boolean hasRecords(RoomMember seat) {
        return matchParticipantRepository.existsByRoomMember_Id(seat.getId())
            || snapshotRepository.existsByRoomMemberId(seat.getId());
    }

    private boolean isChipRoom(Room room) {
        if (room.getBoardGameId() == null) return false;
        return boardGameRepository.findById(room.getBoardGameId()).map(BoardGame::isChipGame).orElse(false);
    }

    private Map<Long, String> nicknamesOf(List<Long> memberIds) {
        Map<Long, String> nicknames = new HashMap<>();
        memberRepository.findAllById(memberIds).forEach(m -> nicknames.put(m.getId(), m.getNickname()));
        return nicknames;
    }

    /** 게스트 자리별 판 수·마지막 판·게임방 점수 */
    private record Stats(Map<Long, Object[]> plays, Map<Long, Double> scores) {
        static final Stats EMPTY = new Stats(Map.of(), Map.of());

        long matchCount(Long seatId) {
            Object[] s = plays.get(seatId);
            return s == null ? 0 : ((Number) s[0]).longValue();
        }

        String lastPlayedAt(Long seatId) {
            Object[] s = plays.get(seatId);
            return s == null ? null : utc((LocalDateTime) s[1]);
        }
    }

    private Stats statsOf(Room room, List<Long> seatIds) {
        if (seatIds.isEmpty()) return Stats.EMPTY;
        Map<Long, Object[]> plays = new HashMap<>();
        for (Object[] row : matchParticipantRepository.countAndLastPlayedBySeats(seatIds)) {
            plays.put((Long) row[0], new Object[] {row[1], row[2]});
        }
        Map<Long, Double> scores = new HashMap<>();
        if (room.getBoardGameId() != null) {
            Set<Long> wanted = new HashSet<>(seatIds);
            for (PlayerGameRating r : ratingRepository.findByRoomIdAndBoardGameIdOrderByGameStatsRatingDesc(
                    room.getId(), room.getBoardGameId())) {
                Long seatId = r.getRoomMember().getId();
                if (wanted.contains(seatId) && r.getPlayCount() > 0) scores.put(seatId, r.getGameStats().getDisplayScore());
            }
        }
        return new Stats(plays, scores);
    }

    private GuestDto.Response toResponse(RoomMember g, Stats stats, boolean claimPending) {
        return new GuestDto.Response(
            g.getId(), g.publicMemberId(), g.getId(), g.getGuestName(),
            stats.matchCount(g.getId()), stats.lastPlayedAt(g.getId()), stats.scores().get(g.getId()), claimPending);
    }

    private GuestDto.ClaimResponse toClaimResponse(GuestClaim c, Stats stats, Map<Long, String> nicknames) {
        RoomMember g = c.getGuestSeat();
        return new GuestDto.ClaimResponse(
            c.getId(), g.getId(), g.getGuestName(),
            stats.matchCount(g.getId()), stats.scores().get(g.getId()),
            c.getRequesterMemberId(), nicknames.get(c.getRequesterMemberId()),
            c.getStatus().name(), utc(c.getCreatedAt()));
    }

    /** 경기 기록과 같이 UTC 벽시계에 Z를 붙여 절대 시각으로 내보낸다 */
    private static String utc(LocalDateTime t) {
        return t == null ? null : t + "Z";
    }
}
