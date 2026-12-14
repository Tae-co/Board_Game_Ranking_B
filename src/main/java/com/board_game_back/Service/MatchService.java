package com.board_game_back.Service;

import com.board_game_back.Exception.AppException;
import com.board_game_back.Exception.ErrorCode;
import com.board_game_back.DTO.MatchDto;
import com.board_game_back.DTO.MatchDto.ResultResponse;
import com.board_game_back.Entity.BoardGame;
import com.board_game_back.Entity.MatchParticipant;
import com.board_game_back.Entity.MatchRecord;
import com.board_game_back.Entity.Member;
import com.board_game_back.Entity.MemberRole;
import com.board_game_back.Entity.PlayerGameRating;
import com.board_game_back.Entity.Room;
import com.board_game_back.Entity.RoomMember;
import com.board_game_back.Repository.BoardGameRepository;
import com.board_game_back.Repository.MatchRecordRepository;
import com.board_game_back.Repository.MemberRepository;
import com.board_game_back.Repository.PlayerGameRatingRepository;
import com.board_game_back.Repository.RoomMemberRepository;
import com.board_game_back.Repository.RoomRepository;
import com.board_game_back.Utils.RatingConstants;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MatchService {

    private final MatchRecordRepository matchRecordRepository;
    private final PlayerGameRatingRepository ratingRepository;
    private final BoardGameRepository boardGameRepository;
    private final MemberRepository memberRepository;
    private final RatingCalculator ratingCalculator;
    private final RoomRepository roomRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final RoomSeasonService roomSeasonService;
    private final SeasonRolloverService seasonRolloverService;

    @Transactional
    public List<ResultResponse> recordMatchResult(MatchDto.ResultRequest request, Long requesterId) {
        if (request.boardGameId() == null || request.roomId() == null) {
            throw new AppException(ErrorCode.MATCH_REQUEST_INCOMPLETE);
        }
        validateParticipants(request.participants());
        roomMemberRepository.findByRoomIdAndMemberId(request.roomId(), requesterId)
            .orElseThrow(() -> new AppException(ErrorCode.ROOM_MEMBER_ONLY_RECORD));

        BoardGame game = boardGameRepository.findById(request.boardGameId())
            .orElseThrow(() -> new AppException(ErrorCode.UNKNOWN_GAME));

        Room room = roomRepository.findById(request.roomId())
            .orElseThrow(() -> new AppException(ErrorCode.ROOM_NOT_FOUND));

        // 점수는 (멤버, 게임, 방)마다 한 줄이다. 방의 게임이 아닌 경기를 받으면 같은 방에 멤버 점수 줄이
        // 하나 더 생겨, 방 랭킹에는 안 보이는 점수가 쌓이고 LP 수정 같은 (멤버, 방) 조회가 깨진다.
        // 게임이 비어 있는 방은 한 방 한 게임(2026-03) 이전에 만든 방이라 막지 않는다.
        if (room.getBoardGameId() != null && !room.getBoardGameId().equals(game.getId())) {
            throw new AppException(ErrorCode.MATCH_GAME_NOT_ROOM_GAME);
        }

        // 정각 스케줄러를 기다리면 시즌 종료 후 최대 1시간 동안의 경기가 지난 시즌 점수에 섞인다 (§22).
        seasonRolloverService.rolloverIfDue(room.getId());

        MatchRecord matchRecord = MatchRecord.builder().boardGame(game).room(room).recordedByMemberId(requesterId).build();

        List<RatingCalculator.PlayerResult> calcResults = new ArrayList<>();
        List<MatchParticipant> participants = new ArrayList<>();
        List<PlayerGameRating> gameRatings = new ArrayList<>();

        // 참가자는 반드시 이 방의 자리여야 한다. 요청자만 검증하면 임의 memberId를
        // 참가자로 넣어 남의 레이팅을 조작할 수 있으므로 각 참가자도 검증한다. (#17)
        List<RoomMember> seats = resolveSeats(request.roomId(), request.participants(), Set.of(), game);
        for (int i = 0; i < seats.size(); i++) {
            MatchDto.ParticipantRequest pr = request.participants().get(i);
            RoomMember seat = seats.get(i);

            PlayerGameRating gameRating = ratingRepository.findByRoomMemberAndBoardGame(seat, game)
                .orElseGet(() -> ratingRepository.save(
                    PlayerGameRating.builder().roomMember(seat).boardGame(game).room(room).build()
                ));

            calcResults.add(new RatingCalculator.PlayerResult(
                seat.getId(), pr.placement(), gameRating.getPlayCount(), gameRating.getGameStats()
            ));

            MatchParticipant mp = new MatchParticipant(matchRecord, seat, pr.placement());
            if (pr.scoresJson() != null) mp.updateScoresJson(pr.scoresJson());
            applyChipRequest(mp, game, pr);
            participants.add(mp);
            gameRatings.add(gameRating);
        }

        if (game.isChipGame()) {
            List<MatchDto.ResultResponse> responseList = new ArrayList<>();
            for (int i = 0; i < participants.size(); i++) {
                MatchParticipant participant = participants.get(i);
                PlayerGameRating gameRating = gameRatings.get(i);
                applyChipResult(participant, gameRating, matchRecord.getPlayedAt());
                ratingRepository.save(gameRating);
                responseList.add(resultResponse(participant));
            }
            matchRecordRepository.save(matchRecord);
            return responseList;
        }

        ratingCalculator.calculateMultiplayerRatings(
            calcResults, RatingConstants.isCasualRules(matchRecord.getPlayedAt()));

        List<MatchDto.ResultResponse> responseList = new ArrayList<>();

        for (int i = 0; i < participants.size(); i++) {
            MatchParticipant participant = participants.get(i);
            RatingCalculator.PlayerResult calcResult = calcResults.get(i);
            PlayerGameRating gameRating = gameRatings.get(i);
            Member member = participant.getRoomMember().getMember();

            double ratingChange = calcResult.newStats.getDisplayScore()
                - gameRating.getGameStats().getDisplayScore();
            participant.updateRatingChange(ratingChange);

            gameRating.getGameStats().update(
                calcResult.newStats.getRating(),
                calcResult.newStats.getRatingDeviation(),
                0.0
            );
            gameRating.addPlayCount();
            gameRating.updateLastPlayedAt(matchRecord.getPlayedAt());
            if (participant.getPlacement() == 1) {
                gameRating.addWinCount();
            } else {
                gameRating.addLoseCount();
            }

            // 전체 랭킹·티어는 회원만. 게스트는 게임방 점수만 쌓인다
            if (member != null) {
                double newMu = calcResult.newStats.getRating();
                double newDisplayScore = calcResult.newStats.getDisplayScore();
                boolean memberChanged = false;
                if (newMu > member.getOverallStats().getRating()) {
                    member.getOverallStats().update(newMu, calcResult.newStats.getRatingDeviation(), 0.0);
                    memberChanged = true;
                }
                if (newDisplayScore > member.getBestDisplayScore()) {
                    member.updateBestDisplayScore(newDisplayScore);
                    memberChanged = true;
                }
                if (memberChanged) memberRepository.save(member);
            }

            ratingRepository.save(gameRating);
            responseList.add(resultResponse(participant));
        }

        matchRecordRepository.save(matchRecord);
        return responseList;
    }

    @Transactional
    public List<MatchDto.MatchHistoryResponse> getMatchHistory(Long roomId) {
        Room room = roomRepository.findById(roomId).orElseThrow();
        List<MatchRecord> matches = room.getBoardGameId() != null
            ? matchRecordRepository.findByRoomIdAndBoardGameIdWithParticipants(roomId, room.getBoardGameId())
            : matchRecordRepository.findByRoomIdWithParticipants(roomId);

        return matches.stream()
            .map(m -> new MatchDto.MatchHistoryResponse(
                m.getId(),
                m.getBoardGame().getId(),
                m.getBoardGame().getName(),
                m.getPlayedAt().toString() + "Z",
                m.getParticipants().stream()
                    .map(p -> new MatchDto.ParticipantHistoryResponse(
                        p.getRoomMember().publicMemberId(),
                        p.getRoomMember().displayName(),
                        p.getRoomMember().profileImage(),
                        p.getPlacement(),
                        p.getRatingChange(),
                        p.getScoresJson(),
                        p.getRoomMember().getId(),
                        p.getRoomMember().isGuest()
                    ))
                    .sorted(Comparator.comparingInt(MatchDto.ParticipantHistoryResponse::placement))
                    .collect(Collectors.toList())
            ))
            .collect(Collectors.toList());
    }

    @Transactional
    public List<MatchDto.ResultResponse> updateMatchResult(Long matchId, MatchDto.ResultRequest request, Long requesterId) {
        MatchRecord match = matchRecordRepository.findById(matchId)
            .orElseThrow(() -> new AppException(ErrorCode.MATCH_NOT_FOUND));

        Long roomId = match.getRoom().getId();
        RoomMember rm = roomMemberRepository.findByRoomIdAndMemberId(roomId, requesterId)
            .orElseThrow(() -> new AppException(ErrorCode.NOT_ROOM_MEMBER));
        if (rm.getRole() != MemberRole.HOST) {
            throw new AppException(ErrorCode.ROOM_OWNER_ONLY_EDIT_MATCH);
        }

        Long boardGameId = match.getBoardGame().getId();
        validateParticipants(request.participants());

        // 나간 사람은 원래 이 경기에 있었으면 그대로 둘 수 있다 (새로 넣지는 못한다)
        Set<Long> originalSeatIds = match.getParticipants().stream()
            .map(p -> p.getRoomMember().getId()).collect(Collectors.toSet());

        // 기록과 같은 규칙: 방 자리가 아닌 사람을 넣으면 남의 레이팅이 바뀐다 (#17)
        List<RoomMember> seats = resolveSeats(roomId, request.participants(), originalSeatIds, match.getBoardGame());
        List<MatchParticipant> newParticipants = new ArrayList<>();
        for (int i = 0; i < seats.size(); i++) {
            MatchDto.ParticipantRequest pr = request.participants().get(i);
            RoomMember seat = seats.get(i);
            MatchParticipant newMp = new MatchParticipant(match, seat, pr.placement());
            if (pr.scoresJson() != null) newMp.updateScoresJson(pr.scoresJson());
            applyChipRequest(newMp, match.getBoardGame(), pr);
            newParticipants.add(newMp);
        }

        match.getParticipants().clear();
        match.getParticipants().addAll(newParticipants);
        matchRecordRepository.save(match);

        recalculateRatings(roomId, boardGameId);

        List<MatchDto.ResultResponse> responseList = new ArrayList<>();
        for (MatchParticipant mp : match.getParticipants()) {
            responseList.add(resultResponse(mp));
        }
        return responseList;
    }

    /**
     * 요청 순서대로 참가자의 자리. memberId와 roomMemberId로 같은 자리를 두 번 가리킬 수 있어 자리로 다시 중복을 본다.
     * 게스트만으로는 기록하지 못한다 (가짜 게스트끼리 점수 쌓기). 칩 게임에는 게스트를 넣지 않는다 (1차 범위 밖).
     */
    private List<RoomMember> resolveSeats(Long roomId, List<MatchDto.ParticipantRequest> participants,
                                          Set<Long> keepableSeatIds, BoardGame game) {
        List<RoomMember> seats = new ArrayList<>();
        Set<Long> seatIds = new HashSet<>();
        for (MatchDto.ParticipantRequest pr : participants) {
            RoomMember seat = resolveSeat(roomId, pr, keepableSeatIds);
            if (!seatIds.add(seat.getId())) throw new AppException(ErrorCode.MATCH_DUPLICATE_PARTICIPANT);
            if (seat.isGuest() && game.isChipGame()) throw new AppException(ErrorCode.GUEST_NOT_IN_CHIP_GAME);
            seats.add(seat);
        }
        if (seats.stream().allMatch(RoomMember::isGuest)) throw new AppException(ErrorCode.MATCH_NEEDS_MEMBER);
        return seats;
    }

    /**
     * 참가자 → 게임방 자리. roomMemberId가 오면 자리로 찾고, 없으면 옛 앱처럼 memberId로 지금 자리를 찾는다.
     * 나간 자리는 회원이 없어 roomMemberId로만 찾을 수 있고, keepableSeatIds(수정 전 그 경기에 있던 자리)일 때만 받는다.
     */
    private RoomMember resolveSeat(Long roomId, MatchDto.ParticipantRequest pr, Set<Long> keepableSeatIds) {
        if (pr.roomMemberId() != null) {
            return roomMemberRepository.findById(pr.roomMemberId())
                .filter(seat -> seat.getRoom().getId().equals(roomId))
                .filter(seat -> !seat.isLeft() || keepableSeatIds.contains(seat.getId()))
                .orElseThrow(() -> new AppException(ErrorCode.PARTICIPANT_NOT_ROOM_MEMBER));
        }
        memberRepository.findById(pr.memberId())
            .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));
        return roomMemberRepository.findByRoomIdAndMemberId(roomId, pr.memberId())
            .orElseThrow(() -> new AppException(ErrorCode.PARTICIPANT_NOT_ROOM_MEMBER));
    }

    private static MatchDto.ResultResponse resultResponse(MatchParticipant mp) {
        RoomMember seat = mp.getRoomMember();
        return new MatchDto.ResultResponse(seat.publicMemberId(), seat.displayName(), mp.getPlacement(), mp.getRatingChange(),
            seat.getId(), seat.isGuest());
    }

    @Transactional
    public void deleteMatch(Long matchId, Long requesterId) {
        MatchRecord match = matchRecordRepository.findById(matchId)
            .orElseThrow(() -> new AppException(ErrorCode.MATCH_TO_DELETE_NOT_FOUND));

        if (match.getRoom() == null) {
            throw new AppException(ErrorCode.MATCH_WITHOUT_ROOM);
        }

        Long roomId = match.getRoom().getId();
        Long boardGameId = match.getBoardGame().getId();

        RoomMember roomMember = roomMemberRepository.findByRoomIdAndMemberId(roomId, requesterId)
            .orElseThrow(() -> new AppException(ErrorCode.NOT_ROOM_MEMBER));
        if (roomMember.getRole() != MemberRole.HOST) {
            throw new AppException(ErrorCode.ROOM_OWNER_ONLY_DELETE_MATCH);
        }

        matchRecordRepository.delete(match);
        recalculateRatings(roomId, boardGameId);
    }

    /**
     * 새로 들어오는 기록·수정 요청만 검사한다. 재계산은 저장된 경기를 그대로 다시 돌리므로 여기를 거치지 않는다
     * (회원 탈퇴로 참가 줄이 빠진 옛 경기가 있어도 리플레이는 그대로 된다).
     * 동순위(1, 1, 3)는 허용한다.
     */
    private void validateParticipants(List<MatchDto.ParticipantRequest> participants) {
        if (participants == null || participants.size() < 2) {
            throw new AppException(ErrorCode.MATCH_TOO_FEW_PARTICIPANTS);
        }
        Set<Long> memberIds = new HashSet<>();
        Set<Long> seatIds = new HashSet<>();
        for (MatchDto.ParticipantRequest pr : participants) {
            boolean fresh = pr.roomMemberId() != null ? seatIds.add(pr.roomMemberId())
                : pr.memberId() != null && memberIds.add(pr.memberId());
            if (!fresh) {
                throw new AppException(ErrorCode.MATCH_DUPLICATE_PARTICIPANT);
            }
            if (pr.placement() < 1 || pr.placement() > participants.size()) {
                throw new AppException(ErrorCode.MATCH_INVALID_PLACEMENT);
            }
        }
    }

    private void recalculateRatings(Long roomId, Long boardGameId) {
        Room room = roomRepository.findById(roomId).orElseThrow();
        BoardGame game = boardGameRepository.findById(boardGameId).orElseThrow();

        List<PlayerGameRating> allRatings = ratingRepository
            .findByRoomIdAndBoardGameIdOrderByGameStatsRatingDesc(roomId, boardGameId);
        // 자리(room_member)마다 한 줄. 나간 자리도 상대로 계산에 들어간다 — 빼면 남은 사람 점수가 바뀐다
        Map<Long, PlayerGameRating> ratingBySeatId = new HashMap<>();
        for (PlayerGameRating gr : allRatings) {
            gr.reset();
            ratingBySeatId.put(gr.getRoomMember().getId(), gr);
        }

        List<MatchRecord> matches = matchRecordRepository
            .findByRoomIdAndBoardGameIdWithParticipantsAsc(roomId, boardGameId);

        // 리셋된 적 있는 방은 현재 시즌 경기만 리플레이한다. 이게 없으면 재계산 한 번에
        // 지난 시즌 점수가 통째로 부활해 롤오버가 무의미해진다. null = 아직 리셋된 적 없음.
        LocalDateTime seasonStart = roomSeasonService.currentSeasonStartUtc(roomId);

        for (MatchRecord match : matches) {
            if (seasonStart != null && match.getPlayedAt() != null
                && match.getPlayedAt().isBefore(seasonStart)) continue;

            if (game.isChipGame()) {
                for (MatchParticipant mp : match.getParticipants()) {
                    PlayerGameRating gr = ratingBySeatId.computeIfAbsent(mp.getRoomMember().getId(), id ->
                        ratingRepository.save(PlayerGameRating.builder()
                            .roomMember(mp.getRoomMember()).boardGame(game).room(room).build()));
                    applyChipResult(mp, gr, match.getPlayedAt());
                }
                continue;
            }

            List<RatingCalculator.PlayerResult> calcResults = new ArrayList<>();
            List<MatchParticipant> participants = match.getParticipants();

            for (MatchParticipant mp : participants) {
                Long seatId = mp.getRoomMember().getId();
                PlayerGameRating gr = ratingBySeatId.computeIfAbsent(seatId, id -> {
                    PlayerGameRating nr = PlayerGameRating.builder()
                        .roomMember(mp.getRoomMember()).boardGame(game).room(room).build();
                    return ratingRepository.save(nr);
                });
                calcResults.add(new RatingCalculator.PlayerResult(
                    seatId, mp.getPlacement(), gr.getPlayCount(), gr.getGameStats()
                ));
            }

            if (calcResults.size() < 2) continue;

            ratingCalculator.calculateMultiplayerRatings(
                calcResults, RatingConstants.isCasualRules(match.getPlayedAt()));

            for (int i = 0; i < participants.size(); i++) {
                MatchParticipant mp = participants.get(i);
                RatingCalculator.PlayerResult result = calcResults.get(i);
                PlayerGameRating gr = ratingBySeatId.get(mp.getRoomMember().getId());

                double ratingChange = result.newStats.getDisplayScore() - gr.getGameStats().getDisplayScore();
                mp.updateRatingChange(ratingChange);

                gr.getGameStats().update(result.newStats.getRating(), result.newStats.getRatingDeviation(), 0.0);
                gr.addPlayCount();
                gr.updateLastPlayedAt(match.getPlayedAt());
                if (mp.getPlacement() == 1) gr.addWinCount();
                else gr.addLoseCount();
            }
        }

        ratingRepository.saveAll(ratingBySeatId.values());

        // 나간 자리의 점수 줄은 랭킹에 안 나오므로 지운다 (계산에는 위에서 이미 썼다)
        List<PlayerGameRating> leftSeatRatings = ratingBySeatId.values().stream()
            .filter(gr -> gr.getRoomMember().isLeft())
            .collect(Collectors.toList());
        if (!leftSeatRatings.isEmpty()) ratingRepository.deleteAll(leftSeatRatings);

        for (PlayerGameRating gr : ratingBySeatId.values()) {
            Member member = gr.getRoomMember().getMember();
            if (member == null) continue; // 나간 자리·게스트: 전체 랭킹을 가질 회원이 없다
            refreshOverall(member);
        }
    }

    /** 회원의 전체 랭킹 점수 = 게임방 점수 중 최고. 칩 게임 잔고는 Elo가 아니라 섞지 않는다 */
    public void refreshOverall(Member member) {
        List<PlayerGameRating> allPlayed = ratingRepository.findPlayedEloByMemberId(member.getId());
        allPlayed.stream()
            .max(Comparator.comparingDouble(r -> r.getGameStats().getDisplayScore()))
            .ifPresentOrElse(
                best -> {
                    member.getOverallStats().update(
                        best.getGameStats().getRating(),
                        best.getGameStats().getRatingDeviation(),
                        0.0);
                    member.setBestDisplayScore(best.getGameStats().getDisplayScore());
                },
                member::resetBestDisplayScore
            );
        memberRepository.save(member);
    }

    /** 칩 게임은 손익과 바이인 횟수가 있어야 기록할 수 있다. Elo 게임은 무시한다. */
    private void applyChipRequest(MatchParticipant mp, BoardGame game, MatchDto.ParticipantRequest pr) {
        if (!game.isChipGame()) return;
        if (pr.chipDelta() == null) throw new AppException(ErrorCode.CHIP_DELTA_REQUIRED);
        if (pr.buyIns() == null || pr.buyIns() < 1) throw new AppException(ErrorCode.BUY_INS_INVALID);
        mp.updateChipResult(pr.chipDelta(), pr.buyIns());
    }

    /** 칩 게임 한 판: Elo·전체 랭킹을 건드리지 않고 손익만 누적한다. 1등(우승자)만 승리로 센다. */
    private void applyChipResult(MatchParticipant mp, PlayerGameRating gr, LocalDateTime playedAt) {
        int delta = mp.getChipDelta() != null ? mp.getChipDelta() : 0;
        int rebuys = mp.getBuyIns() != null ? Math.max(0, mp.getBuyIns() - 1) : 0;
        gr.applyChipResult(delta, rebuys);
        mp.updateRatingChange(delta);
        gr.addPlayCount();
        gr.updateLastPlayedAt(playedAt);
        if (mp.getPlacement() == 1) gr.addWinCount();
        else gr.addLoseCount();
    }

    @Transactional
    public void recalculateAllRatings() {
        List<Object[]> pairs = matchRecordRepository.findDistinctRoomBoardGamePairs();
        for (Object[] pair : pairs) {
            Long roomId = ((Number) pair[0]).longValue();
            Long boardGameId = ((Number) pair[1]).longValue();
            recalculateRatings(roomId, boardGameId);
        }
    }
}
