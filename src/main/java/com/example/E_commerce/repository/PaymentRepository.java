package com.example.E_commerce.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.example.E_commerce.models.Payment;
import com.example.E_commerce.models.PaymentMethod;
import com.example.E_commerce.models.PaymentStatus;

public interface PaymentRepository extends JpaRepository<Payment, Long>{

    @Override
    @EntityGraph(attributePaths = "order")
    List<Payment> findAll();

    @EntityGraph(attributePaths = "order")
    List<Payment> findByOrder_Id(Long orderId);

    boolean existsByOrder_Id(Long orderId);

    boolean existsByOrder_IdAndStatusIn(Long orderId, Collection<PaymentStatus> statuses);

    boolean existsByOrder_IdAndStatusInAndIdNot(Long orderId, Collection<PaymentStatus> statuses, Long id);

    @EntityGraph(attributePaths = "order")
    List<Payment> findByOrder_IdIn(List<Long> orderIds);

    @EntityGraph(attributePaths = "order")
    Optional<Payment> findByPaywayTranId(String paywayTranId);

    @EntityGraph(attributePaths = "order")
    List<Payment> findByOrder_IdAndMethodAndStatusOrderByIdDesc(Long orderId, PaymentMethod method, PaymentStatus status);

    @Override
    @EntityGraph(attributePaths = "order")
    Optional<Payment> findById(Long id);
}
