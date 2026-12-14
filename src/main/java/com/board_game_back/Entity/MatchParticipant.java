package com.board_game_back.Entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MatchParticipant {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "match_participant_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "match_record_id")
    private MatchRecord matchRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "room_member_id")
    private RoomMember roomMember; // 게임방 자리. 게임방이 없는 옛 경기 줄만 null

    private int placement;  // 등수 (1등, 2등...) -> 랭킹 계산의 핵심 지표

    private double ratingChange; // 이 판으로 인해 레이팅이 얼마나 올랐/떨어졌는지 (+15.2, -8.4 등 UI 표시용)

    @Column(columnDefinition = "TEXT")
    private String scoresJson; // 카테고리별 점수 JSON {"settlement":3,"cities":2,...}

    private Integer chipDelta; // 칩 게임에서 이번 판 손익
    private Integer buyIns;    // 칩 게임에서 이번 판 바이인 횟수 (첫 바이인 포함). 리플레이 때 리바이 수를 다시 센다

    @Builder
    public MatchParticipant(MatchRecord matchRecord, RoomMember roomMember, int placement) {
        this.matchRecord = matchRecord;
        this.roomMember = roomMember;
        this.placement = placement;
        matchRecord.getParticipants().add(this);
    }

    public void updateRatingChange(double change) {
        this.ratingChange = change;
    }

    public void updatePlacement(int placement) {
        this.placement = placement;
    }

    public void updateChipResult(Integer chipDelta, Integer buyIns) {
        this.chipDelta = chipDelta;
        this.buyIns = buyIns;
    }

    public void updateScoresJson(String scoresJson) {
        this.scoresJson = scoresJson;
    }

}
