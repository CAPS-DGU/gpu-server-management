package CAPS.CAPS_GPU_Server_Manage.account.domain;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.Column;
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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 일괄 처리의 한 줄: 파일의 줄 번호, 학번, 이름, 결과, 해당 계정, 그 줄에서 준 가입 크레딧. 비밀번호는 남기지 않는다 */
@Entity
@Table(name = "account_batch_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountBatchItem {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "batch_id", nullable = false)
	private AccountBatch batch;

	@Column(name = "row_no")
	private Integer rowNo;

	@Column(name = "student_no", nullable = false, length = 20)
	private String studentNo;

	@Column(length = 50)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private BatchOutcome outcome;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "user_id")
	private User user;

	/** 계정을 만들면서 준 가입 크레딧. 주지 않았으면 null이다 */
	@Column(precision = 12, scale = 2)
	private BigDecimal credits;

	AccountBatchItem(AccountBatch batch, Integer rowNo, String studentNo, String name, BatchOutcome outcome, User user,
			BigDecimal credits) {
		this.batch = batch;
		this.rowNo = rowNo;
		this.studentNo = studentNo.length() > 20 ? studentNo.substring(0, 20) : studentNo;
		this.name = name == null || name.length() <= 50 ? name : name.substring(0, 50);
		this.outcome = outcome;
		this.user = user;
		this.credits = credits;
	}
}
