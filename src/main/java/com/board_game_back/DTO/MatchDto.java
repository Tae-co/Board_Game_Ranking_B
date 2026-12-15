package com.board_game_back.DTO;

import java.util.List;

public class MatchDto {

    public record ResultRequest(
        Long boardGameId,
        Long roomId,
        List<ParticipantRequest> participants
    ) {}

    public record ParticipantRequest(
        Long memberId,
        int placement,
        String scoresJson,
        Integer chipDelta, // 칩 게임에서만. 이번 판 손익
        Integer buyIns,    // 칩 게임에서만. 이번 판 바이인 횟수 (첫 바이인 포함, 1 이상)
        Long roomMemberId  // 게임방 자리. 있으면 memberId 대신 이걸로 찾는다 (나간 자리는 회원이 없다). 옛 앱은 안 보낸다
    ) {}

    public record ResultResponse(
        Long memberId,
        String nickname,
        int placement,
        double ratingChange,
        Long roomMemberId,
        boolean guest   // 이어받기 전 게스트 자리 (nickname은 게스트 이름)
    ) {}

    public record MatchHistoryResponse(
        Long matchId,
        Long boardGameId,
        String gameName,
        String playedAt,
        List<ParticipantHistoryResponse> participants
    ) {}

    public record ParticipantHistoryResponse(
        Long memberId,
        String nickname,
        String profileImage,
        int placement,
        double ratingChange,
        String scoresJson,
        Long roomMemberId,
        boolean guest
    ) {}
}
