package com.board_game_back.Service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.board_game_back.DTO.CommunityDto;
import com.board_game_back.Entity.Community;
import com.board_game_back.Entity.Member;
import com.board_game_back.Exception.AppException;
import com.board_game_back.Exception.ErrorCode;
import com.board_game_back.Repository.BoardGameRepository;
import com.board_game_back.Repository.CommunityAdminRepository;
import com.board_game_back.Repository.CommunityMemberRepository;
import com.board_game_back.Repository.CommunityRepository;
import com.board_game_back.Repository.MemberRepository;
import com.board_game_back.Repository.RoomMemberRepository;
import com.board_game_back.Repository.RoomRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

/** 커뮤니티 만들기: 빈 이름은 저장 전에 거절하고, 앞뒤 공백은 잘라서 저장한다 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CommunityServiceCreateTest {

    private static final Long CREATOR = 15L;

    @Mock private CommunityRepository communityRepository;
    @Mock private CommunityAdminRepository communityAdminRepository;
    @Mock private CommunityMemberRepository communityMemberRepository;
    @Mock private MemberRepository memberRepository;
    @Mock private RoomRepository roomRepository;
    @Mock private RoomMemberRepository roomMemberRepository;
    @Mock private BoardGameRepository boardGameRepository;
    @Mock private RoomService roomService;
    @Mock private GuestService guestService;

    @InjectMocks private CommunityService communityService;

    @BeforeEach
    void setUp() {
        Member creator = Member.builder().nickname("모임장").build();
        ReflectionTestUtils.setField(creator, "id", CREATOR);
        when(memberRepository.findById(CREATOR)).thenReturn(Optional.of(creator));
        when(communityRepository.existsByInviteCode(anyString())).thenReturn(false);
        when(communityRepository.save(any(Community.class))).thenAnswer(inv -> {
            Community c = inv.getArgument(0);
            ReflectionTestUtils.setField(c, "id", 9L);
            return c;
        });
    }

    private static CommunityDto.CreateRequest req(String name) {
        return new CommunityDto.CreateRequest(name, "South Korea", null, null);
    }

    @Test
    void 공백_이름은_거절() {
        for (String name : new String[] {"   ", "", null}) {
            assertThatThrownBy(() -> communityService.createCommunity(req(name), CREATOR))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).code())
                .isEqualTo(ErrorCode.COMMUNITY_NAME_REQUIRED);
        }
        verify(communityRepository, never()).save(any());
    }

    @Test
    void 이름_앞뒤_공백은_잘라서_저장() {
        communityService.createCommunity(req("  금요 보드게임 "), CREATOR);
        ArgumentCaptor<Community> saved = ArgumentCaptor.forClass(Community.class);
        verify(communityRepository).save(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo("금요 보드게임");
    }
}
