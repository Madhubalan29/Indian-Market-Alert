package com.example.stockalert.repository;

import com.example.stockalert.entity.DeliveryLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface DeliveryLogRepository extends JpaRepository<DeliveryLog, UUID> {

    List<DeliveryLog> findByAlertHistoryId(UUID alertHistoryId);

    /**
     * Find failed deliveries for retry — those with status=FAILED and fewer than 3 attempts.
     */
    @Query("""
            SELECT d FROM DeliveryLog d
            WHERE d.status IN ('FAILED', 'RETRYING')
              AND d.attemptCount < 3
              AND (d.lastAttemptAt IS NULL OR d.lastAttemptAt < :retryAfter)
            ORDER BY d.createdAt ASC
            """)
    List<DeliveryLog> findPendingRetries(@Param("retryAfter") Instant retryAfter);

    @Query("""
            SELECT d.channel, d.status, COUNT(d)
            FROM DeliveryLog d
            WHERE d.createdAt >= :since
            GROUP BY d.channel, d.status
            """)
    List<Object[]> getDeliveryStatsSince(@Param("since") Instant since);
}