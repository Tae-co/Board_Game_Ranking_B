package com.board_game_back.Entity;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 게임방 자리. 경기 참가 줄·게임방 점수·시즌 순위는 회원이 아니라 이 자리를 가리킨다 (docs/plans/room-seat.md).
 * 게임방을 나가면 자리는 남고 회원 칸이 비며 나간 시각이 적힌다 — 기록에는 「나간 멤버 #자리id」로 보인다.
 * 다시 들어오면 새 자리를 받는다.
 *
 * <p>게스트(V28)는 회원 없이 이름만 있는 자리다. 이어받기를 승인하면 회원 칸이 채워지고 guestName은 원래 이름으로 남는다.
 */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"room_id", "member_id"}))
@Getter
@NoArgsConstructor
public class RoomMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id")
    private Room room;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member member; // 나간 자리·게스트는 null

    private LocalDateTime leftAt; // UTC. null = 지금 멤버

    @Enumerated(EnumType.STRING)
    private MemberRole role;

    private String guestName; // 게스트로 만든 자리면 그 이름. 이어받은 뒤에도 남는다

    private Long createdByMemberId; // 게스트를 추가한 회원

    public RoomMember(Room room, Member member, MemberRole role) {
        this.room = room;
        this.member = member;
        this.role = role;
    }

    /** 회원 없이 이름만 있는 게스트 자리 */
    public static RoomMember guest(Room room, String name, Long createdByMemberId) {
        RoomMember seat = new RoomMember(room, null, MemberRole.MEMBER);
        seat.guestName = name;
        seat.createdByMemberId = createdByMemberId;
        return seat;
    }

    /** 이어받기 승인: 게스트 자리를 회원 자리로. 경기·점수·시즌 순위 줄은 이 자리를 가리키므로 그대로 넘어간다 */
    public void claimBy(Member member, MemberRole role) {
        this.member = member;
        this.role = role;
    }

    public void promoteToHost() {
        this.role = MemberRole.HOST;
    }

    public void demoteToMember() {
        this.role = MemberRole.MEMBER;
    }

    /** 프론트가 이 접두어로 「나간 멤버」를 알아보고 화면 언어로 바꾼다 (utils/nickname.js) */
    public static final String LEFT_NAME_PREFIX = "나간 멤버 #";

    public boolean isLeft() {
        return leftAt != null;
    }

    /** 아직 이어받지 않은 게스트 */
    public boolean isGuest() {
        return member == null && leftAt == null && guestName != null;
    }

    /** 게임방 나가기: 자리를 남기고 익명으로 만든다 */
    public void leave() {
        this.member = null;
        this.leftAt = LocalDateTime.now(ZoneOffset.UTC);
        this.role = MemberRole.MEMBER;
    }

    public String displayName() {
        if (member != null) return member.getNickname();
        return isGuest() ? guestName : LEFT_NAME_PREFIX + id;
    }

    /**
     * 응답의 memberId. 나간 자리·게스트는 회원이 없어 자리 id에 음수를 붙여 보낸다 — 프론트가 참가자·점수판을 memberId로
     * 구분하므로 한 판의 회원 없는 자리끼리 겹치면 안 되고, 실제 회원 id와도 겹치면 안 된다. 요청은 roomMemberId로 자리를 가리킨다.
     */
    public Long publicMemberId() {
        return member != null ? member.getId() : -id;
    }

    public String profileImage() {
        return member != null ? member.getProfileImage() : null;
    }
}
