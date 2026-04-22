package com.example.stockalert.repository;

import com.example.stockalert.entity.AlertRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface AlertRuleRepository extends JpaRepository<AlertRule, UUID> {

    /**
     * Find all active rules for a given symbol.
     * Used by price tick consumer — runs every 60 seconds, must be fast.
     * Index: idx_rule_symbol + idx_rule_active
     */
    @Query("""
            SELECT r FROM AlertRule r
            JOIN FETCH r.user u
            WHERE r.symbol = :symbol
              AND r.isActive = true
              AND u.isActive = true
            """)
    List<AlertRule> findActiveRulesForSymbol(@Param("symbol") String symbol);

    /**
     * Find active rules for a symbol filtered by specific rule types.
     * Used by market event consumer.
     */
    @Query("""
            SELECT r FROM AlertRule r
            JOIN FETCH r.user u
            WHERE r.symbol = :symbol
              AND r.ruleType IN :ruleTypes
              AND r.isActive = true
              AND u.isActive = true
            """)
    List<AlertRule> findActiveRulesForSymbolAndTypes(
            @Param("symbol") String symbol,
            @Param("ruleTypes") List<String> ruleTypes
    );

    /**
     * Find active rules of a specific type (all symbols, all users).
     * Used by expiry alert consumer.
     */
    @Query("""
            SELECT r FROM AlertRule r
            JOIN FETCH r.user u
            WHERE r.ruleType = :ruleType
              AND r.isActive = true
              AND u.isActive = true
            """)
    List<AlertRule> findActiveRulesByType(@Param("ruleType") String ruleType);

    /**
     * Find all rules for a specific user.
     */
    List<AlertRule> findByUserIdOrderByCreatedAtDesc(UUID userId);

    /**
     * Update last triggered time.
     */
    @Modifying
    @Transactional
    @Query("UPDATE AlertRule r SET r.lastTriggeredAt = :time WHERE r.id = :id")
    void updateLastTriggered(@Param("id") UUID id, @Param("time") Instant time);

    /**
     * Deactivate a one-shot rule after it fires.
     */
    @Modifying
    @Transactional
    @Query("UPDATE AlertRule r SET r.isActive = false WHERE r.id = :id")
    void deactivateRule(@Param("id") UUID id);
}