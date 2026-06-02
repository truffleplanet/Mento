package com.mento.domain.payment.service.command;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.mento.common.error.ErrorCode;
import com.mento.common.error.exception.PaymentException;
import com.mento.domain.payment.dto.request.PaymentApproveReqDto;
import com.mento.domain.payment.dto.request.PaymentReadyReqDto;
import com.mento.domain.payment.dto.response.PaymentApproveResDto;
import com.mento.domain.payment.dto.response.PaymentReadyResDto;
import com.mento.domain.payment.entity.Payment;
import com.mento.domain.payment.event.PaymentApprovedEvent;
import com.mento.domain.payment.factory.PaymentFactory;
import com.mento.domain.payment.repository.PaymentRepository;
import com.mento.domain.payment.service.command.kakao.KakaoPaymentService;
import com.mento.domain.reservation.entity.Reservation;
import com.mento.domain.reservation.service.query.ReservationQueryService;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentCommandServiceImpl implements PaymentCommandService {

	private final PaymentRepository paymentRepository;
	private final PaymentFactory paymentFactory;
	private final KakaoPaymentService kakaoPaymentService;
	private final ReservationQueryService reservationQueryService;
	private final ApplicationEventPublisher eventPublisher;
	private final TransactionTemplate transactionTemplate;
	private final PaymentIdempotencyService idempotencyService;

	@Transactional
	@Override
	public PaymentReadyResDto ready(final PaymentReadyReqDto request, final Long userId) {
		Reservation reservation = reservationQueryService.findById(request.reservationId());

		Payment payment = paymentFactory.createPayment(request);
		payment.assignReservation(reservation);
		Payment savedPayment = paymentRepository.save(payment);

		PaymentReadyResDto response = kakaoPaymentService.ready(savedPayment, request, userId);
		log.info("[Payment] 결제 준비 완료 {paymentId: {}, reservationId: {}, userId: {}}",
			payment.getId(), reservation.getId(), userId);

		return response;
	}

	@Override
	public PaymentApproveResDto approve(final PaymentApproveReqDto request, final Long userId) {
		// Phase 0: 멱등성 검증 — 중복 승인 요청 방어
		idempotencyService.validateNotDuplicate(request.paymentId());

		Payment payment = null;
		try {
			// Phase 1: 결제 정보 조회 (트랜잭션 불필요 — 단순 조회)
			payment = findPaymentById(request.paymentId());

			// Phase 2: 외부 PG사 API 호출 — 트랜잭션 밖에서 실행하여 DB 커넥션 점유 방지
			PaymentApproveResDto response = kakaoPaymentService.approve(payment, request, userId);
			log.info("[Payment] 카카오페이 외부 승인 완료 {paymentId: {}, userId: {}}",
				payment.getId(), userId);

			// Phase 3: 짧은 트랜잭션 — 비관적 락으로 영속 상태 갱신 + 이벤트 발행
			final Long paymentId = payment.getId();
			transactionTemplate.executeWithoutResult(status -> {
				Payment managedPayment = paymentRepository.findByIdWithPessimisticLock(paymentId)
					.orElseThrow(() -> new PaymentException(ErrorCode.PAYMENT_NOT_FOUND));

				managedPayment.updateApprove();

				if (managedPayment.getReservation() != null) {
					eventPublisher.publishEvent(new PaymentApprovedEvent(
						managedPayment.getId(),
						managedPayment.getReservation().getId(),
						userId
					));
					log.info("[Payment] 결제 승인 이벤트 발행 {paymentId: {}, reservationId: {}}",
						managedPayment.getId(), managedPayment.getReservation().getId());
				}
			});

			// Phase 4: 멱등성 키 완료 처리
			idempotencyService.markCompleted(request.paymentId());

			log.info("[Payment] 결제 승인 처리 완료 {paymentId: {}, userId: {}}", payment.getId(), userId);
			return response;
		} catch (Exception e) {
			log.error("[Payment] 결제 승인 중 예외 발생 {paymentId: {}, error: {}}", 
				request.paymentId(), e.getMessage());

			// 실패 시 멱등성 키 해제 → 재시도 허용
			idempotencyService.releaseKey(request.paymentId());

			// 결제 조회는 성공했으나 이후 단계에서 실패한 경우, DB에 확실하게 FAILED 상태 반영
			if (payment != null) {
				try {
					final Long paymentId = payment.getId();
					transactionTemplate.executeWithoutResult(status -> {
						Payment managedPayment = paymentRepository.findByIdWithPessimisticLock(paymentId)
							.orElseThrow(() -> new PaymentException(ErrorCode.PAYMENT_NOT_FOUND));
						managedPayment.updateFail();
					});
					log.info("[Payment] 결제 실패 상태 DB 반영 완료 {paymentId: {}}", payment.getId());
				} catch (Exception dbEx) {
					log.error("[Payment] 결제 실패 상태 DB 반영 중 추가 예외 발생 {paymentId: {}, error: {}}", 
						payment.getId(), dbEx.getMessage());
				}
			}
			throw e;
		}
	}

	@Transactional
	@Override
	public Payment save(final Payment payment) {
		Payment savedPayment = paymentRepository.save(payment);
		log.info("[Payment] 결제 정보 저장 완료 {paymentId: {}, status: {}}", savedPayment.getId(),
			savedPayment.getStatus());
		return savedPayment;
	}

	private Payment findPaymentById(final Long paymentId) {
		return paymentRepository.findById(paymentId)
			.orElseThrow(() -> {
				log.error("[Payment] 결제 정보 조회 실패 {paymentId: {}}", paymentId);
				return new PaymentException(ErrorCode.PAYMENT_NOT_FOUND);
			});
	}
}
