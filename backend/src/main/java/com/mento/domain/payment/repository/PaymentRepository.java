package com.mento.domain.payment.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.mento.domain.payment.entity.Payment;

import jakarta.persistence.LockModeType;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

	@Query("""
		SELECT p
		FROM Payment p
		JOIN FETCH p.reservation r
		JOIN FETCH r.slot s
		JOIN FETCH s.mentorType mt
		WHERE p.id = :id
		""")
	Optional<Payment> findDetailsById(@Param("id") Long id);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Payment p where p.id = :id")
	Optional<Payment> findByIdWithPessimisticLock(@Param("id") Long id);
}
