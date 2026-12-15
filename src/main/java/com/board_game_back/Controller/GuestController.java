package com.board_game_back.Controller;

import com.board_game_back.DTO.GuestDto;
import com.board_game_back.Service.AccessGuard;
import com.board_game_back.Service.GuestService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 게임방 게스트와 이어받기 요청. 권한 검사는 서비스가 한다 (추가·요청은 게임방 멤버, 승인·거절은 커뮤니티 어드민) */
@RestController
@RequestMapping("/api/rooms/{roomId}")
@RequiredArgsConstructor
public class GuestController {

    private final GuestService guestService;
    private final AccessGuard accessGuard;

    @GetMapping("/guests")
    public ResponseEntity<List<GuestDto.Response>> getGuests(
            @PathVariable Long roomId, @AuthenticationPrincipal Long requesterId) {
        accessGuard.requireRoomReader(roomId, requesterId);
        return ResponseEntity.ok(guestService.getGuests(roomId));
    }

    @PostMapping("/guests")
    public ResponseEntity<GuestDto.Response> addGuest(
            @PathVariable Long roomId, @RequestBody GuestDto.CreateRequest request,
            @AuthenticationPrincipal Long requesterId) {
        return ResponseEntity.ok(guestService.addGuest(roomId, request.name(), requesterId));
    }

    @GetMapping("/guest-claims")
    public ResponseEntity<GuestDto.ClaimsResponse> getClaims(
            @PathVariable Long roomId, @AuthenticationPrincipal Long requesterId) {
        accessGuard.requireRoomReader(roomId, requesterId);
        return ResponseEntity.ok(guestService.getClaims(roomId, requesterId));
    }

    @PostMapping("/guests/{guestId}/claims")
    public ResponseEntity<GuestDto.ClaimResponse> requestClaim(
            @PathVariable Long roomId, @PathVariable Long guestId, @AuthenticationPrincipal Long requesterId) {
        return ResponseEntity.ok(guestService.requestClaim(roomId, guestId, requesterId));
    }

    @PostMapping("/guest-claims/{claimId}/approve")
    public ResponseEntity<Void> approve(
            @PathVariable Long roomId, @PathVariable Long claimId, @AuthenticationPrincipal Long requesterId) {
        guestService.approveClaim(roomId, claimId, requesterId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/guest-claims/{claimId}/reject")
    public ResponseEntity<Void> reject(
            @PathVariable Long roomId, @PathVariable Long claimId, @AuthenticationPrincipal Long requesterId) {
        guestService.rejectClaim(roomId, claimId, requesterId);
        return ResponseEntity.noContent().build();
    }
}
