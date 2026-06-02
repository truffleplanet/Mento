package com.mento.domain.payment.service.command;

import java.time.Duration;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.mento.common.error.ErrorCode;
import com.mento.common.error.exception.PaymentException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentIdempotencyService {

	private static final String IDEMPOTENCY_KEY_PREFIX = "payment:approve:";
	private static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);

	private final StringRedisTemplate redisTemplate;

	/**
	 * 결제 승인 요청의 중복 여부를 검사한다.
	 * 동일한 paymentId로 이미 승인 처리가 진행되었으면 예외를 던진다.
	 *
	 * @param paymentId 결제 ID
	 * @throws PaymentException 이미 처리된 결제인 경우
	 */
	public void validateNotDuplicate(final Long paymentId) {
		String key = IDEMPOTENCY_KEY_PREFIX + paymentId;
		Boolean wasAbsent = redisTemplate.opsForValue().setIfAbsent(key, "PROCESSING", IDEMPOTENCY_TTL);

		if (Boolean.FALSE.equals(wasAbsent)) {
			log.warn("[Payment] 중복 결제 승인 요청 감지 {paymentId: {}}", paymentId);
			throw new PaymentException(ErrorCode.PAYMENT_ALREADY_PROCESSED);
		}

		log.info("[Payment] 멱등성 키 등록 {paymentId: {}, ttl: {}}", paymentId, IDEMPOTENCY_TTL);
	}

	/**
	 * 결제 승인이 실패한 경우 멱등성 키를 제거하여 재시도를 허용한다.
	 *
	 * @param paymentId 결제 ID
	 */
	public void releaseKey(final Long paymentId) {
		String key = IDEMPOTENCY_KEY_PREFIX + paymentId;
		redisTemplate.delete(key);
		log.info("[Payment] 멱등성 키 해제 (재시도 허용) {paymentId: {}}", paymentId);
	}

	/**
	 * 결제 승인이 성공한 경우 상태를 COMPLETED로 갱신한다.
	 *
	 * @param paymentId 결제 ID
	 */
	public void markCompleted(final Long paymentId) {
		String key = IDEMPOTENCY_KEY_PREFIX + paymentId;
		redisTemplate.opsForValue().set(key, "COMPLETED", IDEMPOTENCY_TTL);
		log.info("[Payment] 멱등성 키 완료 처리 {paymentId: {}}", paymentId);
	}
}
