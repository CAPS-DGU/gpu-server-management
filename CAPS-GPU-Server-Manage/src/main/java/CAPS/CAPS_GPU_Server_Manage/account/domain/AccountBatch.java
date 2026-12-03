package CAPS.CAPS_GPU_Server_Manage.account.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 명단 일괄 처리 한 번의 기록: 종류, 이름(사유), 파일 이름, 줄 수, 적용한 수, 처리한 관리자 */
@Entity
@Table(name = "account_batch")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountBatch {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private BatchOperation operation;

	@Column(nullable = false, length = 100)
	private String label;

	@Column(name = "file_name", length = 200)
	private String fileName;

	/** 혜택 주기였으면 그 혜택(삭제되면 null) */
	@Column(name = "privilege_id")
	private Long privilegeId;

	@Column(nullable = false)
	private int total;

	@Column(nullable = false)
	private int applied;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "created_by")
	private User createdBy;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@OneToMany(mappedBy = "batch", cascade = CascadeType.PERSIST)
	@OrderBy("id")
	private List<AccountBatchItem> items = new ArrayList<>();

	public static AccountBatch of(BatchOperation operation, String label, String fileName, User createdBy, Long privilegeId) {
		AccountBatch batch = new AccountBatch();
		batch.privilegeId = privilegeId;
		batch.operation = operation;
		batch.label = label;
		batch.fileName = fileName;
		batch.createdBy = createdBy;
		return batch;
	}

	/** credits는 그 줄에서 준 가입 크레딧이다(주지 않았으면 null) */
	public void add(Integer rowNo, String studentNo, String name, BatchOutcome outcome, User user, java.math.BigDecimal credits) {
		items.add(new AccountBatchItem(this, rowNo, studentNo, name, outcome, user, credits));
		total++;
		if (outcome.applies()) {
			applied++;
		}
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
