package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;

/**
 * GET /admin/credits/transactions 의 필터 조건. 비운 필드는 조건으로 적용하지 않는다.
 * q는 잔액이 바뀐 사용자의 학번이나 이름에 포함된 문자열이다. 기간은 from부터 to 전까지다(from 이상, to 미만).
 */
public record CreditSearchCondition(String q, Long userId, CreditType type, Instant from, Instant to) {
}
