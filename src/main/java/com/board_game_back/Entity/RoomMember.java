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
    private Member member; // 나간 자리는 null

    private LocalDateTime leftAt; // UTC. null = 지금 멤버

    @Enumerated(EnumType.STRING)
    private MemberRole role;

    public RoomMember(Room room, Member member, MemberRole role) {
        this.room = room;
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

    /** 게임방 나가기: 자리를 남기고 익명으로 만든다 */
    public void leave() {
        this.member = null;
        this.leftAt = LocalDateTime.now(ZoneOffset.UTC);
        this.role = MemberRole.MEMBER;
    }

    public String displayName() {
        return member != null ? member.getNickname() : LEFT_NAME_PREFIX + id;
    }

    /**
     * 응답의 memberId. 나간 자리는 회원이 없어 자리 id에 음수를 붙여 보낸다 — 프론트가 참가자·점수판을 memberId로
     * 구분하므로 한 판의 나간 사람끼리 겹치면 안 되고, 실제 회원 id와도 겹치면 안 된다. 2단계에서 프론트가 자리 id를 쓰면 없앤다.
     */
    public Long publicMemberId() {
        return member != null ? member.getId() : -id;
    }

    public String profileImage() {
        return member != null ? member.getProfileImage() : null;
    }
}
