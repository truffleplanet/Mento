package com.mento.domain.payment.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.mento.domain.payment.dto.request.PaymentApproveReqDto;
import com.mento.domain.payment.dto.request.PaymentReadyReqDto;
import com.mento.domain.payment.dto.response.PaymentApproveResDto;
import com.mento.domain.payment.dto.response.PaymentInfoDto;
import com.mento.domain.payment.dto.response.PaymentReadyResDto;
import com.mento.domain.payment.entity.Payment;
import com.mento.domain.payment.entity.PaymentMethod;
import com.mento.domain.payment.entity.PaymentStatus;
import com.mento.domain.payment.service.command.PaymentCommandService;
import com.mento.domain.payment.service.facade.PaymentFacadeService;
import com.mento.domain.payment.service.query.PaymentQueryService;

@ExtendWith(MockitoExtension.class)
class PaymentFacadeServiceTest {

	@Mock
	private PaymentCommandService paymentCommandService;

	@Mock
	private PaymentQueryService paymentQueryService;

	@InjectMocks
	private PaymentFacadeService paymentFacadeService;

	private Long userId;
	private Long paymentId;
	private Payment payment;

	@BeforeEach
	void setUp() {
		userId = 1L;
		paymentId = 100L;

		payment = Payment.builder()
			.amount(50000L)
			.paymentMethod(PaymentMethod.KAKAO_PAY)
			.status(PaymentStatus.READY)
			.build();
		ReflectionTestUtils.setField(payment, "id", paymentId);
	}

	@Test
	@DisplayName("결제_준비_성공")
	void 결제_준비_성공() {
		// Given
		PaymentReadyReqDto request = PaymentReadyReqDto.builder()
			.reservationId(1L)
			.itemName("스킨케어 상담")
			.totalAmount(50000L)
			.build();
		PaymentReadyResDto readyResDto = PaymentReadyResDto.builder()
			.paymentId(paymentId)
			.redirectUrl("http://pc.url")
			.build();

		given(paymentCommandService.ready(any(PaymentReadyReqDto.class), any(Long.class)))
			.willReturn(readyResDto);

		// When
		PaymentReadyResDto result = paymentFacadeService.preparePayment(request, userId);

		// Then
		assertThat(result).isNotNull();
		assertThat(result.paymentId()).isEqualTo(paymentId);
		then(paymentCommandService).should(times(1)).ready(request, userId);
	}

	@Test
	@DisplayName("결제_승인_성공")
	void 결제_승인_성공() {
		// Given
		PaymentApproveReqDto request = PaymentApproveReqDto.builder()
			.paymentId(paymentId)
			.pgToken("test_pg_token")
			.build();
		PaymentApproveResDto approveResDto = PaymentApproveResDto.builder()
			.paymentId(paymentId)
			.paidAt(java.time.LocalDateTime.now())
			.build();

		given(paymentCommandService.approve(any(PaymentApproveReqDto.class), any(Long.class)))
			.willReturn(approveResDto);

		// When
		PaymentApproveResDto result = paymentFacadeService.approvePayment(request, userId);

		// Then
		assertThat(result).isNotNull();
		assertThat(result.paymentId()).isEqualTo(paymentId);
		then(paymentCommandService).should(times(1)).approve(request, userId);
	}

	@Test
	@DisplayName("결제_ID_조회_성공")
	void 결제_ID_조회_성공() {
		// Given
		given(paymentQueryService.findById(paymentId))
			.willReturn(payment);

		// When
		PaymentInfoDto result = paymentFacadeService.findPaymentById(paymentId);

		// Then
		assertThat(result).isNotNull();
		assertThat(result.paymentId()).isEqualTo(paymentId);
		then(paymentQueryService).should(times(1)).findById(paymentId);
	}
}
