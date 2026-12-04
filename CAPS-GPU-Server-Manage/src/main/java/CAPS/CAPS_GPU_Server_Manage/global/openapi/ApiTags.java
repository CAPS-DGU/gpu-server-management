package CAPS.CAPS_GPU_Server_Manage.global.openapi;

import java.util.List;

import io.swagger.v3.oas.models.tags.Tag;

/**
 * API 문서의 그룹 이름. 컨트롤러의 @Tag(name = ...)에 지정한다.
 * 문서에는 ordered()의 순서대로 표시된다. 그룹을 추가하면 ordered()에도 추가한다.
 */
public final class ApiTags {

	public static final String AUTH = "인증";
	public static final String ME = "내 계정";
	public static final String SSH_KEY = "SSH 키";
	public static final String INSTANCE = "인스턴스";
	public static final String TIER = "티어";
	public static final String IMAGE = "이미지";
	public static final String CREDIT = "크레딧";
	public static final String LAB = "연구실";
	public static final String NOTIFICATION = "알림";
	public static final String CONFIG = "화면 설정";
	public static final String STATUS = "서비스 상태";
	public static final String STORAGE = "홈";
	public static final String ADMIN_USER = "관리자: 사용자";
	public static final String ADMIN_LAB = "관리자: 연구실";
	public static final String ADMIN_NODE = "관리자: 장비";
	public static final String ADMIN_GPU = "관리자: 그래픽카드";
	public static final String ADMIN_TIER = "관리자: 티어";
	public static final String ADMIN_IMAGE = "관리자: 이미지";
	public static final String ADMIN_INSTANCE = "관리자: 인스턴스";
	public static final String ADMIN_CREDIT = "관리자: 크레딧";
	public static final String ADMIN_EVENT = "관리자: 이벤트";
	public static final String ADMIN_STORAGE = "관리자: 홈";
	public static final String ADMIN_REPORT = "관리자: 보고서";
	public static final String ADMIN_NOTICE = "관리자: 공지";
	public static final String ADMIN_INCIDENT = "관리자: 끊김";
	public static final String ADMIN_ACCOUNT_BATCH = "관리자: 명단 일괄 처리";
	public static final String ADMIN_PRIVILEGE = "관리자: 혜택";
	public static final String RUNNER = "Runner 연동";
	public static final String GATEWAY = "SSH 게이트웨이";

	private ApiTags() {
	}

	static List<Tag> ordered() {
		return List.of(
				tag(AUTH, "가입 신청, 로그인, 액세스 토큰 재발급, 로그아웃. 액세스 토큰 없이 호출한다."),
				tag(ME, "내 정보 조회와 비밀번호 변경."),
				tag(SSH_KEY, "인스턴스에 접속할 때 사용할 공개 키의 등록과 삭제."),
				tag(STORAGE, "인스턴스의 홈. 접속 이름마다 NAS에 하나씩 있고, 같은 이름으로 다시 만들면 이어받는다."),
				tag(INSTANCE, "내 인스턴스의 생성, 조회, 종료."),
				tag(TIER, "인스턴스를 생성할 때 선택할 수 있는 티어와 남은 자리."),
				tag(IMAGE, "인스턴스를 생성할 때 선택할 수 있는 이미지."),
				tag(CREDIT, "내 크레딧 잔액과 내역."),
				tag(LAB, "내 연구실의 크레딧과 사용 내역, 초대의 수락과 거절. 책임자는 구성원 초대, 내보내기, 주 한도 설정, 역할 넘기기."),
				tag(NOTIFICATION, "내 알림 목록과 읽음 처리."),
				tag(CONFIG, "화면에서 사용하는 서버 설정값."),
				tag(STATUS, "GPU 서버 응답 현황과 공지. 로그인하지 않아도 볼 수 있다."),
				tag(ADMIN_USER, "가입 승인, 역할과 소속 변경, 비활성화, 삭제, 비밀번호 초기화."),
				tag(ADMIN_LAB, "연구실 목록, 추가, 이름 수정, 주 크레딧 설정."),
				tag(ADMIN_NODE, "장비(GPU 서버)의 등록, 재측정, 운영 시작, 비우기, 삭제."),
				tag(ADMIN_GPU, "그래픽카드 목록과 카드 나누기(카드에 티어별 자리 수 지정)."),
				tag(ADMIN_TIER, "티어 목록, 추가, 수정."),
				tag(ADMIN_IMAGE, "이미지 목록, 추가, 수정."),
				tag(ADMIN_INSTANCE, "전체 인스턴스 목록과 강제 종료."),
				tag(ADMIN_CREDIT, "크레딧 부여와 조정, 전체 크레딧 내역."),
				tag(ADMIN_EVENT, "이벤트 피드."),
				tag(ADMIN_STORAGE, "모든 사용자의 홈과 삭제."),
				tag(ADMIN_NOTICE, "장애, 점검, 안내 공지의 작성, 수정, 해결 표시, 삭제."),
				tag(ADMIN_INCIDENT, "GPU 서버의 보고 끊김과 백엔드 재시작 기록, 확인 표시."),
				tag(ADMIN_ACCOUNT_BATCH, "학과의 엑셀 명단으로 계정 만들기, 휴면, 활성화, 혜택 주기와 그 기록."),
				tag(ADMIN_PRIVILEGE, "수업, 연구과제 등으로 매주 주는 크레딧(혜택)의 관리."),
				tag(ADMIN_REPORT, "기간 사용 보고서(연구실, 반, 사용자, 장비별 사용 시간과 카드별 용량)."),
				tag(RUNNER, "GPU 서버마다 도는 Runner가 호출하는 API. 연결 보고는 공용 토큰으로, 나머지는 장비별 토큰으로 인증한다."),
				tag(GATEWAY, "EC2의 SSH 게이트웨이가 호출하는 API. 게이트웨이 토큰으로 인증한다."));
	}

	private static Tag tag(String name, String description) {
		return new Tag().name(name).description(description);
	}
}
