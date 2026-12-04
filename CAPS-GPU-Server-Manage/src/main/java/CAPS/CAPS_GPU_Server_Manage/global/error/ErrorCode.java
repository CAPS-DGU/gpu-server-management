package CAPS.CAPS_GPU_Server_Manage.global.error;

import org.springframework.http.HttpStatus;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * API가 반환하는 오류 코드. 상수 이름이 응답의 code 값이고, 상태 코드와 기본 메시지를 함께 정의한다.
 * 메시지는 예외를 던지는 곳에서 바꿔 지정할 수 있다.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

	VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "입력값을 확인해 주세요."),
	PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST, "현재 비밀번호가 다릅니다."),
	SSH_KEY_INVALID(HttpStatus.BAD_REQUEST, "공개 키 형식이 아닙니다. 공개 키(.pub) 파일의 내용을 그대로 붙여 넣어 주세요."),
	INVALID_AMOUNT(HttpStatus.BAD_REQUEST, "금액을 확인해 주세요."),

	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "학번 또는 비밀번호가 올바르지 않습니다."),
	TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "액세스 토큰이 만료되었습니다."),
	TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "인증 정보가 없거나 올바르지 않습니다."),

	ACCOUNT_PENDING(HttpStatus.FORBIDDEN, "관리자 승인을 기다리고 있는 계정입니다."),
	ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "비활성화된 계정입니다."),
	ACCOUNT_DORMANT(HttpStatus.FORBIDDEN, "휴면 계정입니다. 다시 쓰려면 관리자에게 활성화를 요청해 주세요."),
	INITIAL_PASSWORD_EXPIRED(HttpStatus.FORBIDDEN, "초기 비밀번호를 쓸 수 있는 기간이 지났습니다. 관리자에게 다시 받아 주세요."),
	PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN, "비밀번호를 먼저 변경해야 합니다."),
	FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
	TIER_NOT_ALLOWED(HttpStatus.FORBIDDEN, "선택할 수 없는 티어입니다."),

	NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없습니다."),
	METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식입니다."),
	NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "응답은 JSON 형식으로만 제공합니다."),

	STUDENT_NO_DUPLICATED(HttpStatus.CONFLICT, "이미 가입된 학번입니다."),
	USER_NOT_PENDING(HttpStatus.CONFLICT, "승인 대기 중인 계정이 아닙니다."),
	/** 크레딧을 부여하거나 조정한 적이 있는 관리자 계정을 삭제하려 할 때도 이 코드를 반환한다(credit_transaction.created_by 외래 키) */
	USER_IN_USE(HttpStatus.CONFLICT, "실행 중이거나 종료 중인 인스턴스가 있어 삭제할 수 없습니다. 인스턴스를 먼저 종료해 주세요."),
	SSH_KEY_DUPLICATED(HttpStatus.CONFLICT, "이미 등록한 키입니다."),
	SSH_KEY_EXPIRED(HttpStatus.CONFLICT, "사용 기간이 끝난 키입니다. 새 키를 만들어 등록해 주세요."),
	SSH_KEY_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "SSH 키는 10개까지 등록할 수 있습니다."),
	LAB_NAME_DUPLICATED(HttpStatus.CONFLICT, "같은 이름의 연구실이 이미 있습니다."),
	NODE_NAME_DUPLICATED(HttpStatus.CONFLICT, "같은 이름의 장비가 이미 있습니다."),
	INVALID_NODE_STATE(HttpStatus.CONFLICT, "현재 장비 상태에서는 처리할 수 없는 요청입니다."),
	NODE_NOT_READY(HttpStatus.CONFLICT, "운영을 시작할 수 없는 장비입니다."),
	NODE_NOT_EMPTY(HttpStatus.CONFLICT, "활성 인스턴스가 있어 다시 측정할 수 없습니다. 인스턴스가 모두 끝난 뒤에 다시 시도해 주세요."),
	NODE_IN_USE(HttpStatus.CONFLICT, "인스턴스 이력이 있어 삭제할 수 없습니다."),
	TIER_NAME_DUPLICATED(HttpStatus.CONFLICT, "같은 이름의 티어가 이미 있습니다."),
	TIER_IN_USE(HttpStatus.CONFLICT, "인스턴스가 쓴 적이 있는 VRAM 선택지는 지울 수 없습니다. 끄면 새로 만들 수 없게 됩니다."),
	INSTANCE_TIER_IN_USE(HttpStatus.CONFLICT, "VRAM 선택지가 있는 티어는 지울 수 없습니다. 선택지를 먼저 지우거나 티어 제공을 꺼 주세요."),
	NO_CAPACITY(HttpStatus.CONFLICT, "선택한 VRAM에 지금 남은 자리가 없습니다."),
	SERVER_MAINTENANCE(HttpStatus.CONFLICT, "선택한 VRAM을 받는 서버가 점검 중입니다. 잠시 후 다시 시도하거나 다른 선택지를 골라 주세요."),
	INSTANCE_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "동시에 실행할 수 있는 인스턴스 수를 초과했습니다."),
	INSTANCE_NAME_DUPLICATED(HttpStatus.CONFLICT, "같은 이름의 인스턴스가 이미 있습니다."),
	INSUFFICIENT_CREDIT(HttpStatus.CONFLICT, "크레딧이 부족합니다."),
	LAB_CREDIT_UNAVAILABLE(HttpStatus.CONFLICT, "연구실 크레딧을 사용할 수 없습니다."),
	LAB_INVITEE_NOT_FOUND(HttpStatus.NOT_FOUND, "초대할 수 있는 계정을 찾을 수 없습니다. 학번을 확인해 주세요."),
	LAB_ALREADY_MEMBER(HttpStatus.CONFLICT, "이미 이 연구실의 구성원입니다."),
	LAB_INVITATION_DUPLICATED(HttpStatus.CONFLICT, "이미 초대한 사람입니다."),
	LAB_INVITATION_CLOSED(HttpStatus.CONFLICT, "기한이 지났거나 취소된 초대입니다."),
	LAB_HEAD_CANNOT_MOVE(HttpStatus.CONFLICT, "책임자는 다른 연구실로 옮길 수 없습니다. 먼저 책임자 역할을 다른 구성원에게 위임해 주세요."),
	INVALID_INSTANCE_STATE(HttpStatus.CONFLICT, "현재 인스턴스 상태에서는 처리할 수 없는 요청입니다."),
	HOME_IN_USE(HttpStatus.CONFLICT, "이 홈을 쓰는 인스턴스가 실행 중입니다. 인스턴스를 먼저 종료해 주세요."),
	DELETE_PROTECTED(HttpStatus.CONFLICT, "삭제 방지가 켜져 있습니다. 인스턴스 설정에서 끈 뒤 삭제해 주세요."),
	/** 삭제한 계정의 홈이 같은 이름으로 아직 지워지지 않았다(같은 학번으로 계정을 다시 만든 직후) */
	HOME_BEING_DELETED(HttpStatus.CONFLICT, "같은 이름의 이전 홈을 삭제하는 중입니다. 잠시 뒤에 다시 시도해 주세요."),
	/** 노트북을 열 수 없는 인스턴스(실행 중이 아니거나 노트북이 없음) */
	NOTEBOOK_UNAVAILABLE(HttpStatus.CONFLICT, "이 인스턴스에서는 지금 노트북을 열 수 없습니다."),
	/** 사람 확인(작업 증명) */
	CAPTCHA_REQUIRED(HttpStatus.BAD_REQUEST, "사람인지 확인이 필요합니다."),
	CAPTCHA_INVALID(HttpStatus.BAD_REQUEST, "사람 확인이 맞지 않거나 시간이 지났습니다. 다시 시도해 주세요."),
	/** 2단계 로그인 */
	TWO_FACTOR_CODE_INVALID(HttpStatus.BAD_REQUEST, "코드가 맞지 않습니다."),
	TWO_FACTOR_CHALLENGE_EXPIRED(HttpStatus.BAD_REQUEST, "로그인 시간이 지났습니다. 처음부터 다시 로그인해 주세요."),
	TWO_FACTOR_SETUP_REQUIRED(HttpStatus.FORBIDDEN, "관리자는 2단계 로그인을 설정한 뒤에 사용할 수 있습니다."),
	TWO_FACTOR_REQUIRED(HttpStatus.CONFLICT, "관리자는 2단계 로그인을 끌 수 없습니다."),
	TWO_FACTOR_STATE(HttpStatus.CONFLICT, "2단계 로그인의 현재 상태에서는 처리할 수 없는 요청입니다."),
	/** Runner의 상태 보고가 현재 상태에서 허용되지 않는 전이일 때 */
	INVALID_TRANSITION(HttpStatus.CONFLICT, "현재 인스턴스 상태에서 허용되지 않는 보고입니다."),
	/** 다른 그래픽카드가 이미 선점한 인스턴스를 선점하려 할 때(backend-integration.md 2번) */
	ALREADY_PLACED(HttpStatus.CONFLICT, "다른 그래픽카드에 이미 배치된 인스턴스입니다."),
	/** 선점하려는 장비나 그래픽카드가 인스턴스를 받을 수 없을 때 */
	PLACEMENT_REFUSED(HttpStatus.CONFLICT, "이 그래픽카드에 배치할 수 없습니다."),

	UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "요청 본문은 JSON 형식(Content-Type: application/json)으로 보내 주세요."),

	TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 잦습니다. 잠시 뒤에 다시 시도해 주세요."),

	/** 릴리스 목록을 GitHub에서 읽지 못했을 때 */
	RELEASE_LIST_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "릴리스 목록을 가져오지 못했습니다. 잠시 뒤에 다시 시도해 주세요."),

	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다."),
	/** 경로와 인증 설정만 있고 아직 구현하지 않은 API가 반환한다 */
	NOT_IMPLEMENTED(HttpStatus.NOT_IMPLEMENTED, "아직 구현하지 않은 API입니다.");

	private final HttpStatus status;
	private final String message;
}
