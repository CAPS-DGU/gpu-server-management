package CAPS.CAPS_GPU_Server_Manage.outage.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.notice.dto.NoticeResponse;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		상태 페이지의 지난 기록(서울 기준 날짜). `components`는 웹사이트와 로그인(`website`), GPU 서버 전체(`gpu`)이고,
		`servers`는 서버별 기록이며 로그인한 사용자에게만 있다(로그인하지 않았으면 `null`).
		날마다 `downSeconds`(멈춘 시간, GPU 서버 전체는 서버 수로 나눈 값)와 `level`이 있다. `uptimePct`는 기록이 있는 기간의 정상 비율이다.
		`incidents`는 기간 안에 시작한 장애와 점검 공지다(최신순).""")
public record StatusHistory(LocalDate from, LocalDate to, List<Component> components, List<Component> servers,
		List<NoticeResponse> incidents, Instant generatedAt) {

	@Schema(name = "StatusComponent")
	public record Component(String key, String name, BigDecimal uptimePct, List<Day> days) {
	}

	@Schema(name = "StatusDay")
	public record Day(LocalDate date, long downSeconds, DayLevel level) {
	}

	@Schema(enumAsRef = true, description = """
			하루의 상태. `NONE`: 기록 없음(그때는 아직 기록하지 않았거나 서버가 없었다), `OK`: 멈춘 적 없음,
			`MINOR`: 30분 미만 멈춤, `MAJOR`: 30분 이상 멈춤""")
	public enum DayLevel {
		NONE,
		OK,
		MINOR,
		MAJOR
	}
}
