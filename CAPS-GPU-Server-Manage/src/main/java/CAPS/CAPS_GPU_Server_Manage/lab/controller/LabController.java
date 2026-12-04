package CAPS.CAPS_GPU_Server_Manage.lab.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabInviteRequest;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabLimitRequest;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabUsageRow;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.MyLabResponse;
import CAPS.CAPS_GPU_Server_Manage.lab.service.LabMemberService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 내 연구실 API: 연구실 크레딧, 구성원과 초대(책임자), 받은 초대의 수락과 거절 */
@Tag(name = ApiTags.LAB)
@RestController
@RequestMapping("/api/v1/labs")
@RequiredArgsConstructor
public class LabController {

	private final LabMemberService labMemberService;

	@Operation(operationId = "getMyLab", summary = "내 연구실 조회", description = """
			연구실의 이번 주 크레딧, 책임자, 내 주간 한도와 사용량, 내가 받은 초대를 반환한다. 소속이 없으면 `lab`이 `null`이다.
			책임자에게는 구성원(주간 한도, 이번 주 사용량)과 연구실이 보낸 초대도 반환한다.""")
	@GetMapping("/mine")
	public MyLabResponse mine(@AuthenticationPrincipal AuthUser me) {
		return labMemberService.mine(me.userId());
	}

	@Operation(operationId = "listMyLabUsage", summary = "연구실 크레딧 사용 내역 조회", description = """
			연구실 크레딧에서 정산한 사용분을 최신순으로 반환한다. 책임자는 연구실 전체를, 구성원은 자신의 것만 본다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@GetMapping("/mine/usage")
	public PageResponse<LabUsageRow> usage(@AuthenticationPrincipal AuthUser me,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return labMemberService.usage(me.userId(), PageQuery.of(page, size));
	}

	@Operation(operationId = "setLabMemberLimit", summary = "구성원의 주간 한도 설정(책임자)", description = """
			구성원이 한 주에 연구실 크레딧에서 쓸 수 있는 양을 정한다. `weeklyLimit`이 `null`이면 제한 없음이다.
			한도에 닿으면 그 구성원이 연구실 크레딧으로 실행 중인 인스턴스를 플랫폼이 중지한다(1시간 전에 알린다).""")
	@ApiErrors({ ErrorCode.FORBIDDEN, ErrorCode.NOT_FOUND })
	@ApiResponse(responseCode = "204", description = "설정됨")
	@PutMapping("/mine/members/{userId}/weekly-limit")
	public ResponseEntity<Void> setLimit(@AuthenticationPrincipal AuthUser me, @PathVariable Long userId,
			@Valid @RequestBody LabLimitRequest request) {
		labMemberService.setLimit(me.userId(), userId, request);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "handOverLabHead", summary = "책임자 위임(책임자)", description = """
			책임자 역할을 다른 구성원에게 위임한다. 위임한 사람은 구성원으로 남는다.""")
	@ApiErrors({ ErrorCode.FORBIDDEN, ErrorCode.NOT_FOUND })
	@ApiResponse(responseCode = "204", description = "위임함")
	@PostMapping("/mine/members/{userId}/head")
	public ResponseEntity<Void> handOver(@AuthenticationPrincipal AuthUser me, @PathVariable Long userId) {
		labMemberService.handOver(me.userId(), userId);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "removeLabMember", summary = "구성원 제외(책임자)", description = """
			구성원을 연구실에서 제외한다. 그 사람이 연구실 크레딧으로 실행 중인 인스턴스는 1시간 뒤에 중지되고, 홈은 그대로 남는다.
			책임자는 제외할 수 없다.""")
	@ApiErrors({ ErrorCode.FORBIDDEN, ErrorCode.NOT_FOUND })
	@ApiResponse(responseCode = "204", description = "제외함")
	@DeleteMapping("/mine/members/{userId}")
	public ResponseEntity<Void> remove(@AuthenticationPrincipal AuthUser me, @PathVariable Long userId) {
		labMemberService.remove(me.userId(), userId);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "inviteToLab", summary = "학번으로 초대(책임자)", description = """
			사용 중인 계정을 학번으로 초대한다. 초대받은 사람은 자기 콘솔에서 수락하거나 거절한다. 초대는 7일 동안 열려 있다.""")
	@ApiErrors({ ErrorCode.FORBIDDEN, ErrorCode.LAB_INVITEE_NOT_FOUND, ErrorCode.LAB_ALREADY_MEMBER,
			ErrorCode.LAB_INVITATION_DUPLICATED })
	@ApiResponse(responseCode = "201", description = "초대함")
	@PostMapping("/mine/invitations")
	public ResponseEntity<MyLabResponse.Invitation> invite(@AuthenticationPrincipal AuthUser me,
			@Valid @RequestBody LabInviteRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(labMemberService.invite(me.userId(), request));
	}

	@Operation(operationId = "cancelLabInvitation", summary = "보낸 초대 취소(책임자)")
	@ApiErrors({ ErrorCode.FORBIDDEN, ErrorCode.NOT_FOUND, ErrorCode.LAB_INVITATION_CLOSED })
	@ApiResponse(responseCode = "204", description = "취소함")
	@DeleteMapping("/mine/invitations/{invitationId}")
	public ResponseEntity<Void> cancelInvitation(@AuthenticationPrincipal AuthUser me, @PathVariable Long invitationId) {
		labMemberService.cancelInvitation(me.userId(), invitationId);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "acceptLabInvitation", summary = "받은 초대 수락", description = """
			그 연구실의 구성원이 된다. 다른 연구실에 속해 있었으면 옮기고, 전 연구실의 크레딧으로 실행 중인 인스턴스는 1시간 뒤에 중지된다.
			책임자는 먼저 역할을 위임해야 옮길 수 있다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.LAB_INVITATION_CLOSED, ErrorCode.LAB_HEAD_CANNOT_MOVE })
	@ApiResponse(responseCode = "204", description = "수락함")
	@PostMapping("/invitations/{invitationId}/accept")
	public ResponseEntity<Void> accept(@AuthenticationPrincipal AuthUser me, @PathVariable Long invitationId) {
		labMemberService.accept(me.userId(), invitationId);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "declineLabInvitation", summary = "받은 초대 거절")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.LAB_INVITATION_CLOSED })
	@ApiResponse(responseCode = "204", description = "거절함")
	@PostMapping("/invitations/{invitationId}/decline")
	public ResponseEntity<Void> decline(@AuthenticationPrincipal AuthUser me, @PathVariable Long invitationId) {
		labMemberService.decline(me.userId(), invitationId);
		return ResponseEntity.noContent().build();
	}
}
