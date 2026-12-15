package com.board_game_back.DTO;

import com.board_game_back.Entity.RoomMember;
import java.util.List;

public class RankingDto {

    public record GameRankingResponse(
        Integer rank,
        Long memberId,
        String nickname,
        String profileImage,
        double rating,
        int playCount,
        int winCount,
        int loseCount,
        List<Integer> placementCounts, // 인덱스 0 = 1등. 방 랭킹에서만 채운다 (전체 랭킹은 null)
        Integer rebuyCount, // 칩 게임만. 이때 rating = 누적 손익
        Long roomMemberId, // 게임방 자리. 방 랭킹·지난 시즌에서만 (전체 랭킹은 null)
        boolean guest      // 이어받기 전 게스트 — 「게스트」 표시
    ) {
        /** 방 랭킹·지난 시즌: 자리에서 이름·사진·게스트 여부를 읽는다 */
        public static GameRankingResponse ofSeat(Integer rank, RoomMember seat, double rating, int playCount,
                                                 int winCount, int loseCount, List<Integer> placementCounts,
                                                 Integer rebuyCount) {
            return new GameRankingResponse(rank, seat.publicMemberId(), seat.displayName(), seat.profileImage(), rating,
                playCount, winCount, loseCount, placementCounts, rebuyCount, seat.getId(), seat.isGuest());
        }
    }
}
