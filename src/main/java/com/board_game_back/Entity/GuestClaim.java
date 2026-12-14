package com.board_game_back.Entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 게스트 기록 이어받기 요청. 요청자가 고르고 커뮤니티 어드민이 승인·거절한다. 승인 전에는 아무 기록도 안 바뀐다. */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GuestClaim {

    public enum Status { PENDING, APPROVED, REJECTED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "guest_claim_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "guest_room_member_id")
    private RoomMember guestSeat;

    private Long requesterMemberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.PENDING;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = now(); // UTC

    private LocalDateTime decidedAt;

    private Long decidedByMemberId;

    public GuestClaim(RoomMember guestSeat, Long requesterMemberId) {
        this.guestSeat = guestSeat;
        this.requesterMemberId = requesterMemberId;
    }

    public boolean isPending() {
        return status == Status.PENDING;
    }

    public void decide(boolean approved, Long deciderId) {
        this.status = approved ? Status.APPROVED : Status.REJECTED;
        this.decidedByMemberId = deciderId;
        this.decidedAt = now();
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
    }
}
