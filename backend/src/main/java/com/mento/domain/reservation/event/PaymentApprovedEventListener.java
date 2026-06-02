package com.mento.domain.reservation.event;

import java.time.LocalDateTime;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.mento.common.error.ErrorCode;
import com.mento.common.error.exception.PaymentException;
import com.mento.domain.consulting.entity.ConsultingReport;
import com.mento.domain.consulting.factory.ConsultingReportFactory;
import com.mento.domain.consulting.service.command.impl.ConsultingReportCommandServiceImpl;
import com.mento.domain.mentor.entity.MentorType;
import com.mento.domain.mentor.exception.MentortTypeException;
import com.mento.domain.notification.dto.request.NotificationSendReqDto;
import com.mento.domain.notification.entity.NotificationType;
import com.mento.domain.notification.service.NotificationFacadeService;
import com.mento.domain.payment.event.PaymentApprovedEvent;
import com.mento.domain.reservation.entity.Reservation;
import com.mento.domain.reservation.service.query.ReservationQueryService;
import com.mento.domain.timetable.entity.Timetable;
import com.mento.domain.user.entity.User;
import com.mento.domain.user.service.query.UserQueryService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentApprovedEventListener {

	private static final int NOTIFICATION_EXPIRY_MINUTES = 10;

	private static final Long SKINCARE_MENTOR_ID = 1L;
	private static final Long BEAUTY_MENTOR_ID = 6L;
	private static final Long HAIR_MENTOR_ID = 11L;

	private static final String SKINCARE_TYPE = "스킨케어";
	private static final String BEAUTY_TYPE = "뷰티";
	private static final String HAIR_TYPE = "헤어";

	private final ReservationQueryService reservationQueryService;
	private final UserQueryService userQueryService;
	private final ConsultingReportFactory consultingReportFactory;
	private final ConsultingReportCommandServiceImpl consultingReportCommandService;
	private final NotificationFacadeService notificationFacadeService;

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void handlePaymentApproved(final PaymentApprovedEvent event) {
		log.info("[Event] 결제 완료 이벤트 수신 {paymentId: {}, reservationId: {}}",
			event.paymentId(), event.reservationId());

		Reservation reservation = reservationQueryService.findById(event.reservationId());

		// 1. 예약 확정 처리 (보고서 생성, 멘토 배정, 슬롯 증가 등)
		processReservationConfirmation(reservation);

		log.info("[Event] 예약 확정 완료 {reservationId: {}, mentorId: {}}",
			reservation.getId(), reservation.getMentor().getId());

		// 2. 알림 발송
		sendReservationConfirmNotification(reservation);
	}

	private void processReservationConfirmation(final Reservation reservation) {
		ConsultingReport consultingReport = consultingReportFactory.createInitReport();
		reservation.assignConsultingReport(consultingReport);
		consultingReportCommandService.save(consultingReport);

		reservation.getSlot().increaseCapacity();
		assignMentorToReservation(reservation);
		reservation.confirm();
	}

	private void assignMentorToReservation(final Reservation reservation) {
		MentorType mentorType = reservation.getSlot().getMentorType();
		Long mentorId = getMentorIdByType(mentorType.getTypeName());
		User mentor = userQueryService.findById(mentorId);
		reservation.assignMentor(mentor);

		log.info("[Event] 멘토 배정 완료 {reservationId: {}, mentorId: {}, mentorType: {}}",
			reservation.getId(), mentorId, mentorType.getTypeName());
	}

	private Long getMentorIdByType(final String typeName) {
		return switch (typeName) {
			case SKINCARE_TYPE -> SKINCARE_MENTOR_ID;
			case BEAUTY_TYPE -> BEAUTY_MENTOR_ID;
			case HAIR_TYPE -> HAIR_MENTOR_ID;
			default -> throw new MentortTypeException(ErrorCode.INVALID_MENTOR_TYPE);
		};
	}

	private void sendReservationConfirmNotification(final Reservation reservation) {
		try {
			Timetable timetable = reservation.getSlot().getTimetable();
			LocalDateTime consultingStartTime = LocalDateTime.of(
				timetable.getScheduledDate(),
				timetable.getScheduledTime()
			);
			LocalDateTime notificationExpiry = consultingStartTime.plusMinutes(NOTIFICATION_EXPIRY_MINUTES);

			notificationFacadeService.sendNotification(NotificationSendReqDto.builder()
				.targetMemberId(reservation.getUser().getId())
				.type(NotificationType.RESERVATION_CONFIRMED)
				.content(reservation.getSlot().getMentorType().getTypeName())
				.expiredAt(notificationExpiry)
				.build()
			);

			log.info("[Event] 예약 확정 알림 발송 성공 {reservationId: {}, userId: {}}",
				reservation.getId(), reservation.getUser().getId());
		} catch (Exception e) {
			log.error("[Event] 예약 확정 알림 발송 실패 {reservationId: {}, userId: {}, error: {}}",
				reservation.getId(), reservation.getUser().getId(), e.getMessage());
		}
	}
}
