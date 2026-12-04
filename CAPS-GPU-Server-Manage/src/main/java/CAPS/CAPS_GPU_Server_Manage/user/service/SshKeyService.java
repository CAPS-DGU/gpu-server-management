package CAPS.CAPS_GPU_Server_Manage.user.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKey;
import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKeyRetired;
import CAPS.CAPS_GPU_Server_Manage.user.domain.SshPublicKey;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AddSshKeyRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.SshKeyResponse;
import CAPS.CAPS_GPU_Server_Manage.user.repository.SshKeyRepository;
import CAPS.CAPS_GPU_Server_Manage.user.repository.SshKeyRetiredRepository;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 내 SSH 키 목록, 등록, 삭제. 로그에는 키의 이름과 공개 키, 지문을 남기지 않는다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class SshKeyService {

	/** 한 사람이 등록할 수 있는 키 수. 바꿀 때는 ErrorCode.SSH_KEY_LIMIT_EXCEEDED의 메시지에 적힌 숫자도 함께 수정한다 */
	private static final int MAX_KEYS_PER_USER = 10;

	private final SshKeyRepository sshKeyRepository;
	private final SshKeyRetiredRepository retiredRepository;
	private final SshKeyPolicyService policyService;
	private final UserRepository userRepository;
	private final Clock clock;

	@Transactional(readOnly = true)
	public List<SshKeyResponse> list(Long userId) {
		return sshKeyRepository.findByUserIdOrderByIdAsc(userId).stream().map(SshKeyResponse::from).toList();
	}

	/** 형식 → 중복 → 개수 순서로 확인하고 등록한다. */
	@Transactional
	public SshKeyResponse register(Long userId, AddSshKeyRequest request) {
		SshPublicKey publicKey = SshPublicKey.parse(request.publicKey());
		// 사용자 행을 잠근다. 같은 사용자의 등록 요청이 동시에 들어와도 중복 확인과 개수 확인이 한 번에 하나씩 실행된다
		userRepository.findWithLockById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		Instant now = clock.instant();
		Optional<SshKey> same = sshKeyRepository.findByUserIdAndFingerprint(userId, publicKey.fingerprint());
		if (same.isPresent()) {
			throw new ApiException(same.get().isExpired(now) ? ErrorCode.SSH_KEY_EXPIRED : ErrorCode.SSH_KEY_DUPLICATED);
		}
		if (sshKeyRepository.countByUserId(userId) >= MAX_KEYS_PER_USER) {
			throw new ApiException(ErrorCode.SSH_KEY_LIMIT_EXCEEDED);
		}
		Instant expiresAt = policyService.expiryFor(now);
		// 지웠던 키를 다시 등록하면 기간을 새로 받지 않는다. 기간이 끝난 키는 받지 않고, 남은 키는 원래의 만료 시각을 이어받는다
		Optional<SshKeyRetired> retired = expiresAt == null ? Optional.empty()
				: retiredRepository.findByUserIdAndFingerprint(userId, publicKey.fingerprint());
		if (retired.isPresent()) {
			if (!retired.get().getExpiresAt().isAfter(now)) {
				throw new ApiException(ErrorCode.SSH_KEY_EXPIRED);
			}
			if (retired.get().getExpiresAt().isBefore(expiresAt)) {
				expiresAt = retired.get().getExpiresAt();
			}
		}
		SshKey saved = sshKeyRepository.save(SshKey.of(userId, request.name().strip(), publicKey, expiresAt));
		log.info("SSH 키 등록 userId={} keyId={} keyType={}", userId, saved.getId(), saved.getKeyType());
		return SshKeyResponse.from(saved);
	}

	/** 다른 사용자의 키이면 없는 키와 똑같이 404 예외를 던진다. */
	@Transactional
	public void delete(Long userId, Long keyId) {
		SshKey key = sshKeyRepository.findById(keyId).filter(k -> k.getUserId().equals(userId))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "SSH 키를 찾을 수 없습니다."));
		if (key.getExpiresAt() != null) {
			retiredRepository.findByUserIdAndFingerprint(userId, key.getFingerprint()).ifPresentOrElse(
					r -> r.keep(key.getExpiresAt()),
					() -> retiredRepository.save(SshKeyRetired.of(userId, key.getFingerprint(), key.getExpiresAt())));
		}
		sshKeyRepository.delete(key);
		log.info("SSH 키 삭제 userId={} keyId={}", userId, keyId);
	}
}
