package com.board_game_back.Service;

import static org.assertj.core.api.Assertions.assertThat;

import com.board_game_back.Entity.Community;
import com.board_game_back.Entity.CommunityAdmin;
import com.board_game_back.Entity.CommunityMember;
import com.board_game_back.Entity.Member;
import com.board_game_back.Repository.CommunityAdminRepository;
import com.board_game_back.Repository.CommunityMemberRepository;
import com.board_game_back.Repository.CommunityRepository;
import com.board_game_back.Repository.MemberRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 혼자 남은 커뮤니티의 소유자 탈퇴 — 실제 DB(로컬 Supabase)로 확인한다.
 * 탈퇴는 테스트 트랜잭션 밖에서 커밋되므로 롤백 대신 남은 데이터를 직접 지운다.
 */
@SpringBootTest(properties = "jwt.secret=test-only-secret-not-for-production")
class WithdrawSoleOwnerIT {

    @Autowired MemberService memberService;
    @Autowired MemberRepository memberRepository;
    @Autowired CommunityRepository communityRepository;
    @Autowired CommunityMemberRepository communityMemberRepository;
    @Autowired CommunityAdminRepository communityAdminRepository;

    private final List<Long> memberIds = new ArrayList<>();
    private final List<Long> communityIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long id : communityIds) {
            communityAdminRepository.deleteAll(communityAdminRepository.findByCommunityId(id));
            communityMemberRepository.deleteAll(communityMemberRepository.findByCommunityId(id));
            communityRepository.deleteById(id);
        }
        memberRepository.deleteAllById(memberIds);
    }

    private Member member(String name) {
        Member m = memberRepository.save(Member.builder().nickname(name + UUID.randomUUID().toString().substring(0, 6)).build());
        memberIds.add(m.getId());
        return m;
    }

    private Community community(Member owner, Member... others) {
        Community c = communityRepository.save(new Community("테스트" + UUID.randomUUID().toString().substring(0, 6), "South Korea", null, owner.getId()));
        communityIds.add(c.getId());
        communityMemberRepository.save(new CommunityMember(c, owner));
        communityAdminRepository.save(new CommunityAdmin(c, owner));
        for (Member m : others) communityMemberRepository.save(new CommunityMember(c, m));
        return c;
    }

    @Test
    void 혼자_남은_커뮤니티의_소유자가_탈퇴하면_커뮤니티도_지워진다() {
        Member owner = member("혼자");
        Community alone = community(owner);

        memberService.withdraw(owner.getId());

        assertThat(memberRepository.existsById(owner.getId())).isFalse();
        assertThat(communityRepository.existsById(alone.getId())).isFalse();
        assertThat(communityAdminRepository.findByCommunityId(alone.getId())).isEmpty();
        assertThat(communityMemberRepository.findByCommunityId(alone.getId())).isEmpty();
    }

    @Test
    void 멤버가_있는_커뮤니티의_소유자가_탈퇴하면_소유권이_넘어간다() {
        Member owner = member("주인");
        Member other = member("남는");
        Community shared = community(owner, other);

        memberService.withdraw(owner.getId());

        assertThat(memberRepository.existsById(owner.getId())).isFalse();
        assertThat(communityRepository.findById(shared.getId()).orElseThrow().getCreatedBy()).isEqualTo(other.getId());
    }

    @Test
    void 혼자인_커뮤니티와_멤버가_있는_커뮤니티를_함께_소유해도_탈퇴된다() {
        Member owner = member("주인");
        Member other = member("남는");
        Community alone = community(owner);
        Community shared = community(owner, other);

        memberService.withdraw(owner.getId());

        assertThat(memberRepository.existsById(owner.getId())).isFalse();
        assertThat(communityRepository.existsById(alone.getId())).isFalse();
        assertThat(communityRepository.findById(shared.getId()).orElseThrow().getCreatedBy()).isEqualTo(other.getId());
        assertThat(communityAdminRepository.findByCommunityId(shared.getId()))
            .extracting(a -> a.getMember().getId()).containsExactly(other.getId());
    }
}
