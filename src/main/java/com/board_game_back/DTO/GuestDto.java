package com.board_game_back.DTO;

import java.util.List;

public class GuestDto {

    public record CreateRequest(String name) {}

    /**
     * 게임방 게스트 = 회원 없는 게임방 자리. 경기 기록 요청의 participants[]에는 roomMemberId로 보낸다.
     * guestId는 roomMemberId와 같다 (화면이 게스트를 고르는 id). memberId는 다른 응답과 같이 -자리id.
     * score: 이 게임방 게임 점수 (아직 한 판도 안 했으면 null). claimPending: 이어받기 요청이 어드민 승인을 기다리는 중
     */
    public record Response(
        Long guestId,
        Long memberId,
        Long roomMemberId,
        String name,
        long matchCount,
        String lastPlayedAt,
        Double score,
        boolean claimPending
    ) {}

    public record ClaimResponse(
        Long claimId,
        Long guestId,
        String guestName,
        long matchCount,
        Double score,
        Long requesterId,
        String requesterNickname,
        String status,
        String createdAt
    ) {}

    /**
     * pending: 처리할 요청 (커뮤니티 어드민에게만, 아니면 빈 목록). 오래된 것부터.
     * mine: 내가 보낸 요청 중 가장 최근 것 (없으면 null). 거절됨을 보여 주려고 요청자가 읽는다.
     * playedHere: 내가 이 게임방에서 한 판이라도 했는지 (시즌과 상관없이). 0판 멤버에게만 이어받기 카드를 띄운다
     */
    public record ClaimsResponse(
        boolean canDecide,
        boolean playedHere,
        List<ClaimResponse> pending,
        ClaimResponse mine
    ) {}
}
