package CAPS.CAPS_GPU_Server_Manage.user.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKey;
import CAPS.CAPS_GPU_Server_Manage.user.domain.SshPublicKey;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AddSshKeyRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.SshKeyResponse;
import CAPS.CAPS_GPU_Server_Manage.user.repository.SshKeyRepository;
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
	private final UserRepository userRepository;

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
		if (sshKeyRepository.existsByUserIdAndFingerprint(userId, publicKey.fingerprint())) {
			throw new ApiException(ErrorCode.SSH_KEY_DUPLICATED);
		}
		if (sshKeyRepository.countByUserId(userId) >= MAX_KEYS_PER_USER) {
			throw new ApiException(ErrorCode.SSH_KEY_LIMIT_EXCEEDED);
		}
		SshKey saved = sshKeyRepository.save(SshKey.of(userId, request.name().strip(), publicKey));
		log.info("SSH 키 등록 userId={} keyId={} keyType={}", userId, saved.getId(), saved.getKeyType());
		return SshKeyResponse.from(saved);
	}

	/** 다른 사용자의 키이면 없는 키와 똑같이 404 예외를 던진다. */
	@Transactional
	public void delete(Long userId, Long keyId) {
		if (sshKeyRepository.deleteOwned(userId, keyId) == 0) {
			throw new ApiException(ErrorCode.NOT_FOUND, "SSH 키를 찾을 수 없습니다.");
		}
		log.info("SSH 키 삭제 userId={} keyId={}", userId, keyId);
	}
}
