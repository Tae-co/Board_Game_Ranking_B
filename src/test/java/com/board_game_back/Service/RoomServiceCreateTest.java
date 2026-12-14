package com.board_game_back.Service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.board_game_back.Entity.BoardGame;
import com.board_game_back.Entity.Member;
import com.board_game_back.Entity.Room;
import com.board_game_back.Exception.AppException;
import com.board_game_back.Exception.ErrorCode;
import com.board_game_back.Repository.BoardGameRepository;
import com.board_game_back.Repository.CommunityAdminRepository;
import com.board_game_back.Repository.CommunityMemberRepository;
import com.board_game_back.Repository.CommunityRepository;
import com.board_game_back.Repository.MatchParticipantRepository;
import com.board_game_back.Repository.MatchRecordRepository;
import com.board_game_back.Repository.MemberRepository;
import com.board_game_back.Repository.PlayerGameRatingRepository;
import com.board_game_back.Repository.RoomMemberRepository;
import com.board_game_back.Repository.RoomRepository;
import com.board_game_back.Repository.RoomSeasonRepository;
import com.board_game_back.Repository.SeasonRankSnapshotRepository;
import java.time.LocalDate;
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

/** 게임방 만들기 입력 검증: 빈 게임방 이름·없는 게임·빈 시즌 이름은 저장 전에 거절한다. 시즌 이름 null은 「시즌 1」로 보인다. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RoomServiceCreateTest {

    private static final Long HOST = 1L;
    private static final Long COMMUNITY_ID = 10L;
    private static final Long GAME_ID = 5L;
    private static final Long MISSING_GAME_ID = 99999L;
    private static final LocalDate END = LocalDate.now().plusDays(30);

    @Mock private RoomRepository roomRepository;
    @Mock private RoomMemberRepository roomMemberRepository;
    @Mock private MemberRepository memberRepository;
    @Mock private PlayerGameRatingRepository playerGameRatingRepository;
    @Mock private BoardGameRepository boardGameRepository;
    @Mock private MatchRecordRepository matchRecordRepository;
    @Mock private MatchParticipantRepository matchParticipantRepository;
    @Mock private CommunityAdminRepository communityAdminRepository;
    @Mock private CommunityMemberRepository communityMemberRepository;
    @Mock private CommunityRepository communityRepository;
    @Mock private RoomSeasonService roomSeasonService;
    @Mock private SeasonRankSnapshotRepository seasonRankSnapshotRepository;
    @Mock private RoomSeasonRepository roomSeasonRepository;

    @InjectMocks private RoomService roomService;

    @BeforeEach
    void setUp() {
        Member host = Member.builder().nickname("방장").build();
        ReflectionTestUtils.setField(host, "id", HOST);
        when(memberRepository.findById(HOST)).thenReturn(Optional.of(host));
        when(communityAdminRepository.existsByCommunityIdAndMemberId(COMMUNITY_ID, HOST)).thenReturn(true);
        when(boardGameRepository.findById(GAME_ID)).thenReturn(Optional.of(BoardGame.builder().name("CATAN").build()));
        when(boardGameRepository.findById(MISSING_GAME_ID)).thenReturn(Optional.empty());
        when(roomRepository.existsByInviteCode(anyString())).thenReturn(false);
        when(roomRepository.save(any(Room.class))).thenAnswer(inv -> {
            Room r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 100L);
            return r;
        });
        when(roomMemberRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private void assertRejected(String roomName, Long gameId, String seasonName, ErrorCode code) {
        assertThatThrownBy(() -> roomService.createRoom(roomName, HOST, gameId, COMMUNITY_ID, seasonName, END))
            .isInstanceOf(AppException.class)
            .extracting(e -> ((AppException) e).code())
            .isEqualTo(code);
        verify(roomRepository, never()).save(any());
    }

    @Test
    void 공백_게임방_이름은_거절() {
        assertRejected("   ", GAME_ID, "시즌1", ErrorCode.ROOM_NAME_REQUIRED);
    }

    @Test
    void 게임방_이름_없음은_거절() {
        assertRejected(null, GAME_ID, "시즌1", ErrorCode.ROOM_NAME_REQUIRED);
    }

    @Test
    void 없는_게임은_거절() {
        assertRejected("카탄방", MISSING_GAME_ID, "시즌1", ErrorCode.UNKNOWN_GAME);
    }

    @Test
    void 공백_시즌_이름은_거절() {
        assertRejected("카탄방", GAME_ID, "  ", ErrorCode.SEASON_NAME_REQUIRED);
    }

    @Test
    void 시즌_이름_null은_그대로_만든다() {
        Room room = roomService.createRoom("카탄방", HOST, GAME_ID, COMMUNITY_ID, null, END);
        assertThat(room.getName()).isEqualTo("카탄방");
        verify(roomSeasonService).createFirstSeason(eq(100L), eq(COMMUNITY_ID), eq(null), eq(END));
    }

    @Test
    void 게임방_이름_앞뒤_공백은_잘라서_저장() {
        roomService.createRoom("  카탄방  ", HOST, GAME_ID, COMMUNITY_ID, "시즌1", END);
        ArgumentCaptor<Room> saved = ArgumentCaptor.forClass(Room.class);
        verify(roomRepository).save(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo("카탄방");
    }
}
