package CAPS.CAPS_GPU_Server_Manage.account.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.account.domain.AccountBatch;

public interface AccountBatchRepository extends JpaRepository<AccountBatch, Long> {

	@EntityGraph(attributePaths = "createdBy")
	List<AccountBatch> findTop100ByOrderByCreatedAtDescIdDesc();

	@EntityGraph(attributePaths = { "createdBy", "items" })
	Optional<AccountBatch> findWithItemsById(Long id);
}
