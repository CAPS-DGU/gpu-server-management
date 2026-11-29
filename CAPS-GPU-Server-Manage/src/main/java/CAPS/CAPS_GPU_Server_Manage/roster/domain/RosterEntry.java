package CAPS.CAPS_GPU_Server_Manage.roster.domain;

import java.time.Instant;
import java.util.Locale;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 명단의 한 사람. 이름이 있으면 가입할 때 이름도 맞아야 한다. 한 번 쓰면(usedBy) 다시 쓰지 않는다 */
@Entity
@Table(name = "roster_entry")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RosterEntry {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "roster_id")
	private Roster roster;

	@Column(name = "student_no", nullable = false, length = 20)
	private String studentNo;

	@Column(length = 50)
	private String name;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "used_by")
	private User usedBy;

	@Column(name = "used_at")
	private Instant usedAt;

	public static RosterEntry of(Roster roster, String studentNo, String name) {
		RosterEntry entry = new RosterEntry();
		entry.roster = roster;
		entry.studentNo = studentNo;
		entry.name = name;
		return entry;
	}

	/** 이름이 없는 항목은 학번만 보고, 있으면 공백과 대소문자를 무시하고 비교한다 */
	public boolean nameMatches(String signupName) {
		return name == null || normalize(name).equals(normalize(signupName));
	}

	public boolean isUsed() {
		return usedBy != null;
	}

	public void use(User user, Instant now) {
		this.usedBy = user;
		this.usedAt = now;
	}

	public static String normalize(String name) {
		return name == null ? "" : name.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
	}
}
