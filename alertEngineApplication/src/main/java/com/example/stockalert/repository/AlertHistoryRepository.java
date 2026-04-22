package com.example.stockalert.repository;

import com.example.stockalert.entity.AlertHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface AlertHistoryRepository extends JpaRepository<AlertHistory, UUID> {

    List<AlertHistory> findByUserIdOrderByTriggeredAtDesc(UUID userId);

    @Query("""
            SELECT h FROM AlertHistory h
            WHERE h.user.id = :userId
              AND h.triggeredAt >= :since
            ORDER BY h.triggeredAt DESC
            """)
    List<AlertHistory> findRecentByUser(@Param("userId") UUID userId, @Param("since") Instant since);

    @Query("SELECT COUNT(h) FROM AlertHistory h WHERE h.user.id = :userId AND h.triggeredAt >= :since")
    long countAlertsForUserSince(@Param("userId") UUID userId, @Param("since") Instant since);
}