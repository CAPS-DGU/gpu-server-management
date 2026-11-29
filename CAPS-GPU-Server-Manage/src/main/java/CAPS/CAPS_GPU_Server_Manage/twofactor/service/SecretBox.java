package CAPS.CAPS_GPU_Server_Manage.twofactor.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;

/**
 * 2단계 로그인 비밀 값을 DB에 암호화해 둔다(AES-256-GCM). 키는 JWT 서명 키에서 용도 이름으로 유도한다(HMAC-SHA256).
 * DB 백업만으로는 비밀 값을 읽을 수 없다. JWT 서명 키를 바꾸면 저장된 비밀 값을 읽을 수 없게 되므로 사용자는 2단계 로그인을 다시 설정해야 한다.
 */
@Component
public class SecretBox {

	private static final String PURPOSE = "caps.two-factor.secret.v1";
	private static final SecureRandom RANDOM = new SecureRandom();
	private final SecretKeySpec key;

	public SecretBox(AppProperties properties) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(properties.jwt().secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			this.key = new SecretKeySpec(mac.doFinal(PURPOSE.getBytes(StandardCharsets.UTF_8)), "AES");
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	public String seal(String plain) {
		try {
			byte[] iv = new byte[12];
			RANDOM.nextBytes(iv);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
			byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
			return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + sealed.length).put(iv).put(sealed).array());
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	public String open(String sealedText) {
		try {
			byte[] all = Base64.getDecoder().decode(sealedText);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, all, 0, 12));
			return new String(cipher.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
		} catch (GeneralSecurityException | IllegalArgumentException e) {
			throw new IllegalStateException("two-factor secret cannot be read (was the JWT secret changed?)", e);
		}
	}
}
